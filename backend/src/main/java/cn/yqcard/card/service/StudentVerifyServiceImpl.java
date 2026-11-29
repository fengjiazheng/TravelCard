package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.mapper.CardMapper;
import cn.yqcard.card.support.CardHolderSupport;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** {@link StudentVerifyService} 实现：学生证照片上传与后台批量审核（文档 5.4.3）。 */
@Service
public class StudentVerifyServiceImpl implements StudentVerifyService {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final CardMapper cardMapper;
    private final CardHolderMapper holderMapper;
    private final CardHolderSupport support;
    private final ParamService paramService;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final TransactionTemplate tx;

    public StudentVerifyServiceImpl(CardMapper cardMapper, CardHolderMapper holderMapper, CardHolderSupport support,
                                    ParamService paramService, AuditLogService auditLog, NotifyService notifyService,
                                    TransactionTemplate tx) {
        this.cardMapper = cardMapper;
        this.holderMapper = holderMapper;
        this.support = support;
        this.paramService = paramService;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.tx = tx;
    }

    @Override
    @Transactional
    public void submitImages(long cardId, long userId, String openid, List<String> imageUrls) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException(ErrorCode.CARD_NOT_FOUND);
        }
        if (!support.isOwned(card, userId, openid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        if (card.getChannelType() == null || card.getChannelType() != CardStatus.CHANNEL_STUDENT
                || card.getStatus() == null || card.getStatus() != CardStatus.VERIFYING) {
            throw BizException.param("非学生卡或卡状态不支持上传学生证");
        }
        if (imageUrls == null || imageUrls.isEmpty() || imageUrls.size() > 2) {
            throw BizException.param("学生证照片须为 1~2 张");
        }
        CardHolderEntity holder = card.getHolderId() == null ? null : holderMapper.selectById(card.getHolderId());
        if (holder == null) {
            throw BizException.param("该卡尚未实名");
        }
        if (holder.getVerifyStatus() != null && holder.getVerifyStatus() == CardStatus.VERIFY_REJECTED) {
            throw BizException.param("学生证已驳回，请在订单页选择补差价或退款");
        }
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holder.getId())
                .set(CardHolderEntity::getVerifyStatus, CardStatus.VERIFY_PENDING)
                .set(CardHolderEntity::getVerifyImg, String.join(",", imageUrls))
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
    }

    @Override
    public BatchVerifyResult pass(List<Long> holderIds) {
        List<FailedHolder> failed = new ArrayList<>();
        int success = 0;
        for (Long holderId : holderIds == null ? List.<Long>of() : holderIds) {
            try {
                tx.executeWithoutResult(status -> doPass(holderId));
                success++;
            } catch (BizException e) {
                // 单条业务失败只回滚这一条，不影响其他项
                failed.add(new FailedHolder(holderId, e.getMessage()));
            }
        }
        auditLog.logSystem("student_verify_batch", "card_holder", null,
                "action=pass success=" + success + " failed=" + failed.size());
        return new BatchVerifyResult(success, failed);
    }

    @Override
    public BatchVerifyResult reject(List<Long> holderIds, String reason) {
        if (reason == null || reason.isBlank()) {
            throw BizException.param("驳回原因必填");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > 100) {
            throw BizException.param("驳回原因不能超过 100 字");
        }
        List<FailedHolder> failed = new ArrayList<>();
        int success = 0;
        for (Long holderId : holderIds == null ? List.<Long>of() : holderIds) {
            try {
                tx.executeWithoutResult(status -> doReject(holderId, trimmed));
                success++;
            } catch (BizException e) {
                failed.add(new FailedHolder(holderId, e.getMessage()));
            }
        }
        auditLog.logSystem("student_verify_batch", "card_holder", null,
                "action=reject success=" + success + " failed=" + failed.size());
        return new BatchVerifyResult(success, failed);
    }

    /** 单个持卡人的「通过」：卡 5 → 1、起算日 = 今天；实名行 verify_status = 1、verify_time = now。 */
    private void doPass(long holderId) {
        CardHolderEntity holder = requirePending(holderId);
        List<CardEntity> cards = verifyingCards(holderId);
        if (cards.isEmpty()) {
            throw BizException.param("没有审核中的学生卡");
        }
        LocalDate today = Yq.today();
        cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getHolderId, holderId)
                .eq(CardEntity::getChannelType, CardStatus.CHANNEL_STUDENT)
                .eq(CardEntity::getStatus, CardStatus.VERIFYING)
                .set(CardEntity::getStatus, CardStatus.ACTIVE)
                .set(CardEntity::getStartDate, today)
                .set(CardEntity::getExpireDate, Yq.expireDateOf(today))
                .setSql("version = version + 1"));
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holderId)
                .set(CardHolderEntity::getVerifyStatus, CardStatus.VERIFY_PASSED)
                .set(CardHolderEntity::getVerifyTime, Yq.now())
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
        for (CardEntity card : cards) {
            auditLog.log("student_verify_pass", "card_holder", holderId, null,
                    java.util.Map.of("verifyStatus", CardStatus.VERIFY_PASSED, "cardStatus", CardStatus.ACTIVE),
                    "学生证审核通过，卡号后 4 位 " + Yq.Masks.tail(card.getCardNo(), 4));
            notify(holder, card, true, null);
        }
    }

    /** 单个持卡人的「驳回」：实名行 verify_status = 2、原因、verify_time；卡保持 5。 */
    private void doReject(long holderId, String reason) {
        CardHolderEntity holder = requirePending(holderId);
        List<CardEntity> cards = verifyingCards(holderId);
        if (cards.isEmpty()) {
            throw BizException.param("没有审核中的学生卡");
        }
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holderId)
                .set(CardHolderEntity::getVerifyStatus, CardStatus.VERIFY_REJECTED)
                .set(CardHolderEntity::getVerifyRejectReason, reason)
                .set(CardHolderEntity::getVerifyTime, Yq.now())
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
        for (CardEntity card : cards) {
            auditLog.log("student_verify_reject", "card_holder", holderId, null,
                    java.util.Map.of("verifyStatus", CardStatus.VERIFY_REJECTED), "学生证审核驳回，卡号后 4 位 "
                            + Yq.Masks.tail(card.getCardNo(), 4));
            notify(holder, card, false, reason);
        }
    }

    /** 实名行存在且待审（已处理过的进 failed「已处理」）。 */
    private CardHolderEntity requirePending(long holderId) {
        CardHolderEntity holder = holderMapper.selectById(holderId);
        if (holder == null) {
            throw BizException.param("持卡人不存在");
        }
        if (holder.getVerifyStatus() == null || holder.getVerifyStatus() != CardStatus.VERIFY_PENDING) {
            throw BizException.param("该申请已处理");
        }
        return holder;
    }

    private List<CardEntity> verifyingCards(long holderId) {
        return cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                .eq(CardEntity::getHolderId, holderId)
                .eq(CardEntity::getChannelType, CardStatus.CHANNEL_STUDENT)
                .eq(CardEntity::getStatus, CardStatus.VERIFYING)
                .orderByAsc(CardEntity::getId));
    }

    /** 订阅消息 + 短信（短信 receiver 传手机号后 4 位，不留明文）。 */
    private void notify(CardHolderEntity holder, CardEntity card, boolean passed, String reason) {
        String cardId = String.valueOf(card.getId());
        String tail = Yq.Masks.tail(card.getCardNo(), 4);
        if (passed) {
            if (holder.getOpenid() != null) {
                notifyService.subscribe("student_verify_result", holder.getOpenid(), "学生证审核结果",
                        NotifyService.params("cardNoTail", tail, "result", "通过",
                                "expireDate", Yq.expireDateOf(Yq.today()).toString()),
                        "card", cardId);
            }
            notifyService.sms("student_verify_result", holder.getMobileTail(), "学生证审核通过，年卡已激活",
                    "card", cardId);
            return;
        }
        // 截止日 = 现在 + student.decide_days 天（不落库，订单页按实名行 verify_time 推导）
        String deadline = Yq.now().plusDays(paramService.getInt("student.decide_days")).format(DATE_TIME);
        if (holder.getOpenid() != null) {
            notifyService.subscribe("student_verify_result", holder.getOpenid(), "学生证审核结果",
                    NotifyService.params("cardNoTail", tail, "result", "未通过", "deadline", deadline,
                            "reason", reason == null ? "" : reason),
                    "card", cardId);
        }
        notifyService.sms("student_verify_result", holder.getMobileTail(),
                "学生证审核未通过，请在 " + deadline + " 前选择补差价转市民卡或退款，逾期将自动全额退款",
                "card", cardId);
    }
}
