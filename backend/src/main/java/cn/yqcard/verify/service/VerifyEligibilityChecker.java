package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 核销前的共享校验（开发文档 5.5.3 第 3、5 步；扫码 / 手输 / 后台补录共用）。
 *
 * <p>卡状态拦截表（按顺序）：
 * <pre>
 * status 0 待实名 → 3004；status 5 审核中：学生证待审 3011 / 已驳回 4003；
 * status 3 已冻结 → 3002；4 已退款 → 3013；6 已作废 → 3012；
 * 持卡人授权撤回 / 删除申请中 → 3014；
 * status 1 / 2 且 expire_date 为空或早于核销日 → 3003（detail = 到期日）。
 * </pre>
 * 核销域不写 t_card：卡「有效 / 已过期」但到期日早于核销日时直接返回 3003，不改卡（置过期由 card 模块的定时任务做）。
 */
@Component
public class VerifyEligibilityChecker {
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd");

    /** 学生证核验状态（t_card_holder.verify_status）。 */
    private static final int STUDENT_PENDING = 0;
    private static final int STUDENT_REJECTED = 2;
    /** 个人信息授权 0 已撤回；删除申请 1 申请中 2 已删除。 */
    private static final int AUTH_REVOKED = 0;
    private static final int DELETE_APPLYING = 1;
    private static final int DELETED = 2;

    private final MerchantSpi merchantSpi;
    private final VerifyRecordMapper recordMapper;

    public VerifyEligibilityChecker(MerchantSpi merchantSpi, VerifyRecordMapper recordMapper) {
        this.merchantSpi = merchantSpi;
        this.recordMapper = recordMapper;
    }

    /** 卡状态拦截 + 有效期判断。asOf 为核销日（扫码 / 手输 = 今天，补录 = 实际核销日）。 */
    public void checkCardUsable(CardBrief card, LocalDate asOf) {
        Integer verifyStatus = card.holderVerifyStatus();
        switch (card.status()) {
            case 0 -> throw new BizException(ErrorCode.CARD_NOT_REALNAME);
            case 5 -> {
                if (verifyStatus == null || verifyStatus == STUDENT_PENDING) {
                    throw new BizException(ErrorCode.STUDENT_PENDING);
                }
                if (verifyStatus == STUDENT_REJECTED) {
                    throw new BizException(ErrorCode.STUDENT_REJECTED);
                }
            }
            case 3 -> throw new BizException(ErrorCode.CARD_FROZEN);
            case 4 -> throw new BizException(ErrorCode.CARD_REFUNDED);
            case 6 -> throw new BizException(ErrorCode.CARD_VOID);
            default -> {
                // 1 有效 / 2 已过期：继续按到期日判断
            }
        }
        Integer authStatus = card.holderAuthStatus();
        Integer deleteStatus = card.holderDeleteStatus();
        if ((authStatus != null && authStatus == AUTH_REVOKED)
                || (deleteStatus != null && (deleteStatus == DELETE_APPLYING || deleteStatus == DELETED))) {
            throw new BizException(ErrorCode.CARD_SUSPENDED);
        }
        if ((card.status() == 1 || card.status() == 2)
                && (card.expireDate() == null || card.expireDate().isBefore(asOf))) {
            throw new BizException(ErrorCode.CARD_EXPIRED,
                    card.expireDate() == null ? null : card.expireDate().toString());
        }
    }

    /** 本景区对该卡产品的权益：不存在 / 停用 / 不在有效期 → 3009；当天在不可用日期内 → 3010。 */
    public BenefitBrief requireBenefit(long merchantId, CardBrief card, LocalDate asOf) {
        BenefitBrief benefit = merchantSpi.findBenefit(merchantId, card.productId())
                .orElseThrow(() -> new BizException(ErrorCode.NO_BENEFIT));
        if (benefit.status() != VerifyTypes.ENABLED) {
            throw new BizException(ErrorCode.NO_BENEFIT);
        }
        if (benefit.validFrom() != null && asOf.isBefore(benefit.validFrom())) {
            throw new BizException(ErrorCode.NO_BENEFIT);
        }
        if (benefit.validTo() != null && asOf.isAfter(benefit.validTo())) {
            throw new BizException(ErrorCode.NO_BENEFIT);
        }
        if (isExcluded(benefit.excludeDates(), asOf)) {
            throw new BizException(ErrorCode.HOLIDAY_EXCLUDED);
        }
        return benefit;
    }

    /** 年度限次：limitPerYear > 0 且该卡本景区当年（按 verify_date）有效记录数已达上限 → 3008（detail 已用/上限）。 */
    public void checkYearLimit(CardBrief card, BenefitBrief benefit, LocalDate asOf) {
        if (benefit.limitPerYear() <= 0) {
            return;
        }
        long used = usedThisYear(card.id(), benefit.merchantId(), asOf);
        if (used >= benefit.limitPerYear()) {
            throw new BizException(ErrorCode.YEAR_LIMIT, used + "/" + benefit.limitPerYear());
        }
    }

    /** 该卡在本景区 asOf 所在自然年内的有效核销次数。 */
    public long usedThisYear(long cardId, long merchantId, LocalDate asOf) {
        LocalDate from = asOf.withDayOfYear(1);
        LocalDate to = from.plusYears(1).minusDays(1);
        return recordMapper.selectCount(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)
                .ge(VerifyRecordEntity::getVerifyDate, from)
                .le(VerifyRecordEntity::getVerifyDate, to));
    }

    /** 该卡在本景区某天是否已有有效核销。 */
    public boolean verifiedOn(long cardId, long merchantId, LocalDate date) {
        return recordMapper.selectCount(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .eq(VerifyRecordEntity::getVerifyDate, date)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)) > 0;
    }

    /**
     * 不可用日期判断。每项形如 MM-dd~MM-dd 或 MM-dd；跨年段（如 12-25~01-05）也能判。
     * 格式不合法的项忽略（录入时已校验）。
     */
    static boolean isExcluded(List<String> excludeDates, LocalDate date) {
        if (excludeDates == null || excludeDates.isEmpty()) {
            return false;
        }
        String today = MONTH_DAY.format(date);
        for (String range : excludeDates) {
            if (range == null || range.isBlank()) {
                continue;
            }
            String r = range.trim().replace('～', '~');
            int tilde = r.indexOf('~');
            if (tilde < 0) {
                if (r.equals(today)) {
                    return true;
                }
                continue;
            }
            String from = r.substring(0, tilde).trim();
            String to = r.substring(tilde + 1).trim();
            if (!isMonthDay(from) || !isMonthDay(to)) {
                continue;
            }
            int cmpFrom = today.compareTo(from);
            int cmpTo = today.compareTo(to);
            if (cmpFrom >= 0 && cmpTo <= 0) {
                return true;
            }
            // 跨年：from > to，如 12-25~01-05
            if (from.compareTo(to) > 0 && (cmpFrom >= 0 || cmpTo <= 0)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMonthDay(String s) {
        if (s.length() != 5 || s.charAt(2) != '-') {
            return false;
        }
        try {
            int month = Integer.parseInt(s.substring(0, 2));
            int day = Integer.parseInt(s.substring(3));
            return month >= 1 && month <= 12 && day >= 1 && day <= 31;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 持卡人端看到的权益文案，如「免首道门票 · 每日 1 次 · 每年 12 次」。 */
    static String benefitText(BenefitBrief b) {
        String head = switch (b.benefitType()) {
            case VerifyTypes.BENEFIT_FREE_TICKET -> "免首道门票";
            case VerifyTypes.BENEFIT_DISCOUNT -> discountText(b.discountRate());
            case VerifyTypes.BENEFIT_FREE_TRIAL -> "免费体验";
            default -> "权益";
        };
        String text = head + " · 每日 " + b.limitPerDay() + " 次";
        if (b.limitPerYear() > 0) {
            text += " · 每年 " + b.limitPerYear() + " 次";
        }
        return text;
    }

    /** 折扣率 × 10，最多一位小数：0.80 → 「持卡享 8 折」；0.75 → 「持卡享 7.5 折」；折扣率为空 → 「折扣」。 */
    private static String discountText(BigDecimal rate) {
        if (rate == null) {
            return "折扣";
        }
        BigDecimal fold = rate.multiply(BigDecimal.TEN).stripTrailingZeros();
        String shown = fold.scale() <= 1 ? fold.toPlainString() : fold.setScale(1, RoundingMode.HALF_UP).toPlainString();
        return "持卡享 " + shown + " 折";
    }
}
