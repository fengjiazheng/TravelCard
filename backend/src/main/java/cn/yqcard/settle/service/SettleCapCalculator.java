package cn.yqcard.settle.service;

import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.VerifyRecordSpi;
import cn.yqcard.framework.spi.SpiModels.BillableRecord;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.platform.param.ParamService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * 超封顶清单与建议核减额（文档 5.9.4）。
 *
 * <pre>
 * 对每张本月有有效核销的卡 c：
 *   rows = c 自有效期起算以来全部有效、计费的核销记录，按 verify_time 升序
 *   cum = 0
 *   for r in rows:
 *       billed = min(r.settle_price, max(0, cap − cum))   // 这一笔能计费的部分
 *       deduct = r.settle_price − billed                   // 这一笔应核减的部分
 *       cum    = cum + billed
 *       if r 属于本次出单 and deduct > 0: 建议[c][r.merchant_id] += deduct
 * </pre>
 * 「属于本次出单」= 核销日期落在出单月份内，或调用方指定的跨月补录 / 结转记录
 * （它们归入本次出单月份的结算单，核减也要落在这一张单上）。
 * 封顶之前的记录已在以往结算单结算，不再改动；若某卡在本月之前已超封顶，本月它的核销 deduct 为全额。
 */
@Component
public class SettleCapCalculator {

    /** 全局参数：单卡年度封顶（附录 C，默认 33.30） */
    public static final String PARAM_CAP_AMOUNT = "card.cap_amount";
    /** 卡还没有起算日时的回看起点 */
    private static final LocalDate EPOCH = LocalDate.of(2000, 1, 1);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final VerifyRecordSpi verifyRecordSpi;
    private final CardSpi cardSpi;
    private final ParamService paramService;

    public SettleCapCalculator(VerifyRecordSpi verifyRecordSpi, CardSpi cardSpi, ParamService paramService) {
        this.verifyRecordSpi = verifyRecordSpi;
        this.cardSpi = cardSpi;
        this.paramService = paramService;
    }

    /** 一张超封顶卡的建议核减。byMerchant 按核销时间先后排列。 */
    public record CapCard(long cardId, String cardNoTail, String holderMask, int totalCount, BigDecimal totalAmount,
                          BigDecimal overCap, BigDecimal suggestDeduction, Map<Long, BigDecimal> byMerchant) {
    }

    /** 某个月份的超封顶清单。 */
    public record CapResult(BigDecimal capAmount, List<CapCard> cards) {

        /** 某商户的封顶核减（正数，取全部超封顶卡的建议额之和）。 */
        public BigDecimal merchantDeduction(long merchantId) {
            BigDecimal sum = ZERO;
            for (CapCard card : cards) {
                BigDecimal amount = card.byMerchant().get(merchantId);
                if (amount != null) {
                    sum = sum.add(amount);
                }
            }
            return sum;
        }

        /** 建议核减合计（正数）。 */
        public BigDecimal total() {
            BigDecimal sum = ZERO;
            for (CapCard card : cards) {
                sum = sum.add(card.suggestDeduction());
            }
            return sum;
        }

        public CapCard findCard(long cardId) {
            return cards.stream().filter(c -> c.cardId() == cardId).findFirst().orElse(null);
        }

        /** 某卡在某商户的建议核减额（正数；不在清单中返回 0）。 */
        public BigDecimal suggestFor(long cardId, long merchantId) {
            CapCard card = findCard(cardId);
            if (card == null) {
                return ZERO;
            }
            BigDecimal amount = card.byMerchant().get(merchantId);
            return amount == null ? ZERO : amount;
        }
    }

    /** 只把核销日期落在该月内的记录视为本次出单。 */
    public CapResult compute(YearMonth month) {
        return compute(month, r -> false);
    }

    /**
     * @param month          出单月份
     * @param alsoAttributed 除「核销日期在该月内」之外，还应视为本次出单的记录（跨月补录 / 结转）
     */
    public CapResult compute(YearMonth month, Predicate<BillableRecord> alsoAttributed) {
        BigDecimal cap = paramService.getDecimal(PARAM_CAP_AMOUNT);
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        List<CapCard> cards = new ArrayList<>();
        for (long cardId : verifyRecordSpi.findCardIdsWithBillableInRange(first, last)) {
            Optional<CardBrief> card = cardSpi.findById(cardId);
            LocalDate since = card.map(CardBrief::startDate).orElse(null);
            List<BillableRecord> rows = verifyRecordSpi.findBillableByCardSince(cardId, since == null ? EPOCH : since);
            CapCard evaluated = evaluate(cardId, card.orElse(null), rows, cap, first, last, alsoAttributed);
            if (evaluated != null) {
                cards.add(evaluated);
            }
        }
        // 建议核减额大的排前面，便于财务核对
        cards.sort((a, b) -> {
            int byAmount = b.suggestDeduction().compareTo(a.suggestDeduction());
            return byAmount != 0 ? byAmount : Long.compare(a.cardId(), b.cardId());
        });
        return new CapResult(cap, List.copyOf(cards));
    }

    private static CapCard evaluate(long cardId, CardBrief card, List<BillableRecord> rows, BigDecimal cap,
                                    LocalDate first, LocalDate last, Predicate<BillableRecord> alsoAttributed) {
        BigDecimal cum = ZERO;
        BigDecimal totalAmount = ZERO;
        BigDecimal suggestTotal = ZERO;
        Map<Long, BigDecimal> byMerchant = new LinkedHashMap<>();
        String cardNoTail = card == null ? null : Yq.Masks.tail(card.cardNo(), 4);
        String holderMask = card == null ? null : card.holderMask();
        for (BillableRecord r : rows) {
            if (r.cardNo() != null) {
                cardNoTail = Yq.Masks.tail(r.cardNo(), 4);
            }
            if (r.holderMask() != null) {
                holderMask = r.holderMask();
            }
            BigDecimal price = r.settlePrice() == null ? ZERO : r.settlePrice();
            BigDecimal room = cap.subtract(cum).max(BigDecimal.ZERO);
            BigDecimal billed = price.min(room);
            BigDecimal deduct = price.subtract(billed);
            cum = cum.add(billed);
            totalAmount = totalAmount.add(price);
            LocalDate date = r.verifyTime().toLocalDate();
            boolean inMonth = !date.isBefore(first) && !date.isAfter(last);
            if (deduct.signum() > 0 && (inMonth || alsoAttributed.test(r))) {
                byMerchant.merge(r.merchantId(), deduct, BigDecimal::add);
                suggestTotal = suggestTotal.add(deduct);
            }
        }
        if (suggestTotal.signum() <= 0) {
            return null;
        }
        BigDecimal overCap = totalAmount.subtract(cap).max(BigDecimal.ZERO);
        return new CapCard(cardId, cardNoTail == null ? "" : cardNoTail, holderMask, rows.size(),
                money(totalAmount), money(overCap), money(suggestTotal),
                Collections.unmodifiableMap(new LinkedHashMap<>(byMerchant)));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
