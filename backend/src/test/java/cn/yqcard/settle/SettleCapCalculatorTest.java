package cn.yqcard.settle;

import cn.yqcard.common.Yq;
import cn.yqcard.settle.service.SettleCapCalculator;
import cn.yqcard.settle.service.SettleCapCalculator.CapCard;
import cn.yqcard.settle.service.SettleCapCalculator.CapResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 封顶算法走查（文档 5.9.4 与必测用例 #35）：卡 1234（A 档 25 元），
 * 11-14 娘子关、11-21 藏山、11-26 娘子关 → 本笔计费 25.00 / 8.30 / 0.00，建议核减合计 41.70
 * （娘子关 25.00、藏山 16.70），累计计费 33.30。
 */
class SettleCapCalculatorTest extends SettleTestSupport {

    private static final YearMonth NOVEMBER = YearMonth.of(2026, 11);

    @Autowired
    private SettleCapCalculator calculator;

    /** 文档走查示例：一张卡跨两个景区核销三次。 */
    @Test
    void walkthroughExampleMatchesDoc() {
        long cardId = seedCard();
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 14, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 11, 21, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 26, 10, 0), "25.00");

        CapResult result = calculator.compute(NOVEMBER);

        assertThat(result.cards()).hasSize(1);
        CapCard card = result.cards().get(0);
        assertThat(card.cardId()).isEqualTo(cardId);
        assertThat(card.cardNoTail()).isEqualTo(Yq.Masks.tail(cardNoOf(cardId), 4));
        assertThat(card.holderMask()).isEqualTo("张 *");
        assertThat(card.totalCount()).isEqualTo(3);
        assertThat(card.totalAmount().compareTo(new BigDecimal("75.00"))).isZero();
        assertThat(card.overCap().compareTo(new BigDecimal("41.70"))).isZero();
        assertThat(card.suggestDeduction().compareTo(new BigDecimal("41.70"))).isZero();
        assertThat(card.byMerchant().get(M_NIANGZIGUAN).compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(card.byMerchant().get(M_CANGSHAN).compareTo(new BigDecimal("16.70"))).isZero();
        assertThat(result.total().compareTo(new BigDecimal("41.70"))).isZero();
        assertThat(result.merchantDeduction(M_NIANGZIGUAN).compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(result.merchantDeduction(M_CANGSHAN).compareTo(new BigDecimal("16.70"))).isZero();
        assertThat(result.suggestFor(cardId, M_GUANSHAN).compareTo(BigDecimal.ZERO)).isZero();
        assertThat(result.capAmount().compareTo(new BigDecimal("33.30"))).isZero();
    }

    /** 未超封顶的卡不进清单。 */
    @Test
    void cardUnderCapIsNotListed() {
        long cardId = seedCard();
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 5, 10, 0), "25.00");

        CapResult result = calculator.compute(NOVEMBER);

        assertThat(result.cards()).isEmpty();
        assertThat(result.total().compareTo(BigDecimal.ZERO)).isZero();
    }

    /** 上月之前已超封顶：本月核销 deduct 为全额；往月已结算的记录不再改动。 */
    @Test
    void cardAlreadyOverCapBeforeMonthIsDeductedFully() {
        long cardId = seedCard();
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 10, 14, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 10, 21, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 14, 10, 0), "25.00");

        CapResult result = calculator.compute(NOVEMBER);

        assertThat(result.cards()).hasSize(1);
        CapCard card = result.cards().get(0);
        // 10 月两笔共 50，超出的 16.70 属于 10 月（不在本次出单范围），11 月的 25 全额核减
        assertThat(card.suggestDeduction().compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(card.byMerchant()).containsOnlyKeys(M_NIANGZIGUAN);
        assertThat(card.overCap().compareTo(new BigDecimal("41.70"))).isZero();
        assertThat(card.totalAmount().compareTo(new BigDecimal("75.00"))).isZero();
    }

    /** 跨月补录 / 结转记录：只有调用方指定归属本月时才计入本月的建议核减。 */
    @Test
    void carriedRecordIsAttributedOnlyWhenRequested() {
        long cardId = seedCard();
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 10, 14, 10, 0), "25.00");
        long carried = seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 10, 28, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 14, 10, 0), "25.00");

        CapResult withoutCarried = calculator.compute(NOVEMBER);
        assertThat(withoutCarried.findCard(cardId).suggestDeduction().compareTo(new BigDecimal("25.00"))).isZero();

        CapResult withCarried = calculator.compute(NOVEMBER, r -> Set.of(carried).contains(r.recordId()));
        CapCard card = withCarried.findCard(cardId);
        assertThat(card.suggestDeduction().compareTo(new BigDecimal("41.70"))).isZero();
        assertThat(card.byMerchant().get(M_CANGSHAN).compareTo(new BigDecimal("16.70"))).isZero();
        assertThat(card.byMerchant().get(M_NIANGZIGUAN).compareTo(new BigDecimal("25.00"))).isZero();
    }

    /** 已撤销 / 不计费的记录不参与封顶累计。 */
    @Test
    void excludedAndCancelledRecordsDoNotCount() {
        long cardId = seedCard();
        long excluded = seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 6, 10, 0), "25.00");
        long cancelled = seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 11, 8, 10, 0), "25.00");
        markExclude(excluded, true, "同设备短时多笔");
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL, cancel_time = NOW(),"
                + " cancel_reason = '误扫' WHERE id = ?", cancelled);
        seedVerifyRecord(cardId, M_GUANSHAN, LocalDateTime.of(2026, 11, 9, 10, 0), "18.00");

        CapResult result = calculator.compute(NOVEMBER);

        // 只剩 18 元一笔，远未触顶
        assertThat(result.cards()).isEmpty();
    }

    /** 封顶额读全局参数 card.cap_amount。 */
    @Test
    void capAmountComesFromSysParam() {
        paramService.update("card.cap_amount", "50.00", 1L);
        long cardId = seedCard();
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 14, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 11, 21, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 26, 10, 0), "25.00");

        CapResult result = calculator.compute(NOVEMBER);

        assertThat(result.capAmount().compareTo(new BigDecimal("50.00"))).isZero();
        assertThat(result.findCard(cardId).suggestDeduction().compareTo(new BigDecimal("25.00"))).isZero();
    }

    /** 卡的起算日之前的记录不回看（续费 / 重新起算后年度封顶重新计）。 */
    @Test
    void recordsBeforeStartDateAreIgnored() {
        long cardId = seedCard(LocalDate.of(2026, 11, 10));
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 2, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_NIANGZIGUAN, LocalDateTime.of(2026, 11, 14, 10, 0), "25.00");
        seedVerifyRecord(cardId, M_CANGSHAN, LocalDateTime.of(2026, 11, 21, 10, 0), "25.00");

        CapResult result = calculator.compute(NOVEMBER);

        CapCard card = result.findCard(cardId);
        // 起算日 11-10 之后只有两笔：25 + 8.30，核减 16.70
        assertThat(card.suggestDeduction().compareTo(new BigDecimal("16.70"))).isZero();
        assertThat(card.totalCount()).isEqualTo(2);
    }
}
