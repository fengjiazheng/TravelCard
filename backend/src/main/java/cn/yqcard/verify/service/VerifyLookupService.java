package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import cn.yqcard.verify.support.CardAccess;
import cn.yqcard.verify.vo.VerifyCoreVos.BenefitLookupVo;
import cn.yqcard.verify.vo.VerifyCoreVos.VerifyCardLookupVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 核销端查卡（开发文档 5.5.2 第 2~6 步、7.2.2 #25 扫码查卡 / #26 手输查卡）。
 *
 * <p>查卡只用于检票员人工核对，最终结果以 POST /verify 为准。校验顺序：卡号 → 卡状态 → 动态码（手输跳过）→
 * 权益 / 节假日 → 年度限次。merchantId 一律取 JWT。
 */
@Service
public class VerifyLookupService {
    public static final String CHECK_SCAN = "scan";
    public static final String CHECK_MANUAL = "manual";

    private final CardAccess cardAccess;
    private final DynamicCodeService dynamicCodeService;
    private final VerifyEligibilityChecker eligibility;
    private final VerifyRecordMapper recordMapper;

    public VerifyLookupService(CardAccess cardAccess, DynamicCodeService dynamicCodeService,
                               VerifyEligibilityChecker eligibility, VerifyRecordMapper recordMapper) {
        this.cardAccess = cardAccess;
        this.dynamicCodeService = dynamicCodeService;
        this.eligibility = eligibility;
        this.recordMapper = recordMapper;
    }

    /**
     * @param dynamicCode 动态码，手输时传 null
     * @param checkType   {@link #CHECK_SCAN} / {@link #CHECK_MANUAL}
     */
    public VerifyCardLookupVo lookup(long merchantId, String cardNo, String dynamicCode, String checkType) {
        if (cardNo == null || cardNo.isBlank()) {
            throw BizException.param("卡号不能为空");
        }
        CardBrief card = cardAccess.requireCardByNo(cardNo);
        LocalDate today = Yq.today();
        eligibility.checkCardUsable(card, today);
        if (dynamicCode != null) {
            dynamicCodeService.verify(card.cardNo(), dynamicCode);
        }
        BenefitBrief benefit = eligibility.requireBenefit(merchantId, card, today);
        eligibility.checkYearLimit(card, benefit, today);

        String mask = card.holderMask() == null ? "" : card.holderMask();
        BenefitLookupVo benefitVo = new BenefitLookupVo(
                VerifyEligibilityChecker.benefitText(benefit),
                benefit.benefitType(),
                VerifyTypes.benefitTypeName(benefit.benefitType()),
                benefit.limitPerDay(),
                benefit.limitPerYear(),
                benefit.benefitDesc());
        Integer remainThisYear = benefit.limitPerYear() <= 0 ? null
                : (int) Math.max(0, benefit.limitPerYear() - eligibility.usedThisYear(card.id(), merchantId, today));
        return new VerifyCardLookupVo(
                mask,
                mask,
                Yq.Masks.tail(card.cardNo(), 4),
                card.status(),
                cardStatusName(card.status()),
                card.expireDate(),
                benefitVo,
                eligibility.verifiedOn(card.id(), merchantId, today),
                lastVerifyTime(card.id()),
                remainThisYear,
                checkType);
    }

    /** 该卡最近一条有效核销的时间（任意景区），没有则 null。 */
    private LocalDateTime lastVerifyTime(long cardId) {
        VerifyRecordEntity last = recordMapper.selectOne(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)
                .orderByDesc(VerifyRecordEntity::getVerifyTime)
                .orderByDesc(VerifyRecordEntity::getId)
                .last("LIMIT 1"));
        return last == null ? null : last.getVerifyTime();
    }

    /** 卡状态名（文档 1.5）。 */
    public static String cardStatusName(int status) {
        return switch (status) {
            case 0 -> "待实名";
            case 1 -> "有效";
            case 2 -> "已过期";
            case 3 -> "已冻结";
            case 4 -> "已退款";
            case 5 -> "审核中";
            case 6 -> "已作废";
            default -> "未知";
        };
    }
}
