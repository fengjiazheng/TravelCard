package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import cn.yqcard.verify.support.CardAccess;
import cn.yqcard.verify.vo.VerifyCoreVos.VerifyResult;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 提交核销（开发文档 5.5.3 / 5.5.4 / 5.5.5）：扫码 / 手输（#27）与后台补录（#78）共用同一个 {@link #verify}。
 *
 * <p>口径：核销不算钱，结算时算。核销事务只做三件事——校验、插记录（含结算单价快照 settle_price，原样抄录）、
 * 卡次数 +1（经 {@link CardSpi#onVerifySuccess}，核销域不写 t_card）；不计算、不返回任何金额，不判封顶，不写 cap_flag。
 *
 * <p>防重复三重保障：request_id 幂等（重放返回首次结果）、唯一索引 uk_card_merchant_active
 * （同卡同景区同日只能有一条有效记录）、limit_per_day / limit_per_year 计数校验。
 */
@Service
public class VerifyService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final CardAccess cardAccess;
    private final DynamicCodeService dynamicCodeService;
    private final VerifyEligibilityChecker eligibility;
    private final VerifyRecordMapper recordMapper;
    private final MerchantSpi merchantSpi;
    private final CardSpi cardSpi;
    private final VerifyNotifier notifier;

    /**
     * 核销指令。
     *
     * @param accountId        核销员账号 id；后台补录为 0
     * @param account          核销员登录账号（告警文案用）；后台补录为 null
     * @param merchantId       景区 id（核销端取 JWT；补录入参）
     * @param verifyType       1 扫码 2 手输 3 后台补录
     * @param verifyTime       核销时间；补录为实际核销时间
     * @param requestId        幂等键
     * @param supplementReason 补录原因（补录必填，其余 null）
     */
    public record VerifyCommand(String cardNo, String dynamicCode, long accountId, String account, long merchantId,
                                int verifyType, LocalDateTime verifyTime, String requestId, String ip,
                                String supplementReason) {
    }

    public VerifyService(CardAccess cardAccess, DynamicCodeService dynamicCodeService,
                         VerifyEligibilityChecker eligibility, VerifyRecordMapper recordMapper, MerchantSpi merchantSpi,
                         CardSpi cardSpi, VerifyNotifier notifier) {
        this.cardAccess = cardAccess;
        this.dynamicCodeService = dynamicCodeService;
        this.eligibility = eligibility;
        this.recordMapper = recordMapper;
        this.merchantSpi = merchantSpi;
        this.cardSpi = cardSpi;
        this.notifier = notifier;
    }

    @Transactional
    public VerifyResult verify(VerifyCommand cmd) {
        if (cmd.requestId() == null || cmd.requestId().isBlank()) {
            throw BizException.param("requestId 不能为空");
        }
        if (cmd.verifyTime() == null) {
            throw BizException.param("核销时间不能为空");
        }
        String merchantName = merchantSpi.findMerchant(cmd.merchantId())
                .orElseThrow(() -> BizException.param("景区不存在")).merchantName();

        // 1~4. 校验（只读，不写卡）
        CardBrief card = cardAccess.requireCardByNo(cmd.cardNo());
        LocalDate asOf = cmd.verifyTime().toLocalDate();
        eligibility.checkCardUsable(card, asOf);
        Long codeSlice = null;
        if (cmd.verifyType() == VerifyTypes.TYPE_SCAN) {
            codeSlice = dynamicCodeService.verify(card.cardNo(), cmd.dynamicCode());
        }
        BenefitBrief benefit = eligibility.requireBenefit(cmd.merchantId(), card, asOf);
        eligibility.checkYearLimit(card, benefit, asOf);

        // 5. 幂等：request_id 已存在 → 直接返回首次结果，不再写库
        VerifyRecordEntity replay = recordMapper.selectOne(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getRequestId, cmd.requestId()));
        if (replay != null) {
            return resultOf(replay, verifyCountOf(replay.getCardId()));
        }

        // 先查同卡本景区 active_date = asOf 的有效记录
        VerifyRecordEntity active = findActive(card.id(), cmd.merchantId(), asOf);
        if (active != null) {
            throw verifiedToday(active);
        }

        VerifyRecordEntity record = new VerifyRecordEntity();
        record.setCardId(card.id());
        record.setCardNo(card.cardNo());
        record.setHolderMask(card.holderMask());
        record.setMerchantId(cmd.merchantId());
        record.setMerchantName(merchantName);
        record.setAccountId(cmd.accountId());
        record.setVerifyTime(cmd.verifyTime());
        record.setVerifyDate(asOf);
        record.setVerifyType(cmd.verifyType());
        record.setCodeSlice(codeSlice);
        record.setRequestId(cmd.requestId());
        record.setStatus(VerifyTypes.RECORD_ACTIVE);
        record.setActiveDate(asOf);
        // 单价快照：原样抄录核销当时的结算单价，不做加减
        record.setSettlePrice(benefit.settlePrice());
        record.setSettleExclude(VerifyTypes.EXCLUDE_NO);
        record.setSettleStatus(VerifyTypes.SETTLE_NO);
        record.setSupplementReason(cmd.supplementReason());
        record.setIp(cmd.ip());
        try {
            recordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 并发：另一个请求先写入。request_id 冲突 → 返回首次结果；(card, merchant, active_date) 冲突 → 3007
            VerifyRecordEntity won = recordMapper.selectOne(new LambdaQueryWrapper<VerifyRecordEntity>()
                    .eq(VerifyRecordEntity::getRequestId, cmd.requestId()));
            if (won != null) {
                return resultOf(won, verifyCountOf(won.getCardId()));
            }
            throw verifiedToday(findActive(card.id(), cmd.merchantId(), asOf));
        }

        // 插入后再数一次（并发兜底）
        long todayCount = countActiveOn(card.id(), cmd.merchantId(), asOf);
        if (todayCount > benefit.limitPerDay()) {
            throw verifiedToday(active);
        }
        if (benefit.limitPerYear() > 0) {
            long used = eligibility.usedThisYear(card.id(), cmd.merchantId(), asOf);
            if (used > benefit.limitPerYear()) {
                throw new BizException(ErrorCode.YEAR_LIMIT, used + "/" + benefit.limitPerYear());
            }
        }

        // 卡次数 +1（card 模块负责；异常直接抛出 → 事务回滚）
        cardSpi.onVerifySuccess(card.id());
        int verifyCount = verifyCountOf(card.id());

        // 6. 事务提交后异步通知 / 告警
        notifier.afterVerify(record, card.holderId(), cmd.account(), verifyCount);
        return resultOf(record, verifyCount);
    }

    private VerifyRecordEntity findActive(long cardId, long merchantId, LocalDate activeDate) {
        return recordMapper.selectOne(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .eq(VerifyRecordEntity::getActiveDate, activeDate)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE));
    }

    private long countActiveOn(long cardId, long merchantId, LocalDate date) {
        return recordMapper.selectCount(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .eq(VerifyRecordEntity::getVerifyDate, date)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE));
    }

    private int verifyCountOf(long cardId) {
        return cardSpi.findById(cardId).map(CardBrief::verifyCount).orElse(0);
    }

    private static BizException verifiedToday(VerifyRecordEntity existing) {
        if (existing == null || existing.getVerifyTime() == null) {
            return new BizException(ErrorCode.VERIFIED_TODAY);
        }
        return new BizException(ErrorCode.VERIFIED_TODAY, existing.getVerifyTime().format(TIME));
    }

    private static VerifyResult resultOf(VerifyRecordEntity r, int verifyCount) {
        String mask = r.getHolderMask() == null ? "" : r.getHolderMask();
        return new VerifyResult(
                r.getId(),
                mask,
                mask,
                Yq.Masks.tail(r.getCardNo(), 4),
                r.getMerchantName(),
                r.getVerifyTime(),
                verifyCount,
                r.getVerifyType(),
                r.getStatus());
    }
}
