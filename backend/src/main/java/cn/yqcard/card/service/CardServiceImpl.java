package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.mapper.CardMapper;
import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardHolderSupport;
import cn.yqcard.card.support.CardNumbers;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** {@link CardService} 实现：卡状态变更（冻结 / 解冻 / 延期 / 补发 / 换绑）、到期处理、兑换码卡作废。 */
@Service
public class CardServiceImpl implements CardService {
    static final String MSG_VERSION_CONFLICT = "数据已变更，请刷新后重试";

    private final CardMapper cardMapper;
    private final CardHolderMapper holderMapper;
    private final CardHolderSupport support;
    private final ParamService paramService;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final ChannelSpi channelSpi;

    public CardServiceImpl(CardMapper cardMapper, CardHolderMapper holderMapper, CardHolderSupport support,
                           ParamService paramService, AuditLogService auditLog, NotifyService notifyService,
                           ChannelSpi channelSpi) {
        this.cardMapper = cardMapper;
        this.holderMapper = holderMapper;
        this.support = support;
        this.paramService = paramService;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.channelSpi = channelSpi;
    }

    @Override
    public CardEntity require(long cardId) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException(ErrorCode.CARD_NOT_FOUND);
        }
        return card;
    }

    @Override
    public CardEntity requireOwned(long cardId, long userId, String openid) {
        CardEntity card = require(cardId);
        if (!support.isOwned(card, userId, openid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return card;
    }

    @Override
    public List<CardEntity> listVisible(long userId, String openid) {
        return support.listVisible(userId, openid);
    }

    /** 冻结：仅 1 → 3，写 freeze_reason；冻结不暂停有效期。 */
    @Override
    @Transactional
    public void freeze(long cardId, int version, String reason) {
        String why = requireReason(reason);
        CardEntity card = require(cardId);
        if (card.getStatus() == null || card.getStatus() != CardStatus.ACTIVE) {
            throw stateError(card.getStatus(), "仅有效卡可以冻结");
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getVersion, version)
                .eq(CardEntity::getStatus, CardStatus.ACTIVE)
                .set(CardEntity::getStatus, CardStatus.FROZEN)
                .set(CardEntity::getFreezeReason, why)
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw conflictOrState(cardId, version, "仅有效卡可以冻结");
        }
        auditLog.log("freeze", "card", cardId,
                Map.of("status", CardStatus.ACTIVE), Map.of("status", CardStatus.FROZEN, "reason", why),
                "冻结卡：" + why);
        notifyStatusChanged(card.getHolderId(), card.getCardNo(), "已冻结", why, cardId);
    }

    /** 解冻：3 → 1（未过期）/ 2（已过期）。 */
    @Override
    @Transactional
    public void unfreeze(long cardId, int version, String reason) {
        String why = requireReason(reason);
        CardEntity card = require(cardId);
        if (card.getStatus() == null || card.getStatus() != CardStatus.FROZEN) {
            throw stateError(card.getStatus(), "仅已冻结的卡可以解冻");
        }
        boolean expired = card.getExpireDate() != null && card.getExpireDate().isBefore(Yq.today());
        int target = expired ? CardStatus.EXPIRED : CardStatus.ACTIVE;
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getVersion, version)
                .eq(CardEntity::getStatus, CardStatus.FROZEN)
                .set(CardEntity::getStatus, target)
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw conflictOrState(cardId, version, "仅已冻结的卡可以解冻");
        }
        auditLog.log("unfreeze", "card", cardId, Map.of("status", CardStatus.FROZEN),
                Map.of("status", target), "解冻卡：" + why + (expired ? "（已过期）" : ""));
        notifyStatusChanged(card.getHolderId(), card.getCardNo(), "已解冻" + (expired ? "，卡已过期" : ""), why,
                cardId);
    }

    /** 延期：status ∈ {1, 3}，days 1~365，expire_date 顺延。 */
    @Override
    @Transactional
    public void extend(long cardId, int version, int days, String reason) {
        if (days < 1 || days > 365) {
            throw BizException.param("延期天数须为 1~365");
        }
        String why = requireReason(reason);
        CardEntity card = require(cardId);
        if (!isActiveOrFrozen(card.getStatus()) || card.getExpireDate() == null) {
            throw stateError(card.getStatus(), "仅有效或已冻结的卡可以延期");
        }
        LocalDate newExpire = card.getExpireDate().plusDays(days);
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getVersion, version)
                .in(CardEntity::getStatus, CardStatus.ACTIVE, CardStatus.FROZEN)
                .set(CardEntity::getExpireDate, newExpire)
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw conflictOrState(cardId, version, "仅有效或已冻结的卡可以延期");
        }
        auditLog.log("extend", "card", cardId, Map.of("expireDate", card.getExpireDate().toString()),
                Map.of("expireDate", newExpire.toString(), "days", days), "延期 " + days + " 天：" + why);
        notifyStatusChanged(card.getHolderId(), card.getCardNo(), "有效期延长 " + days + " 天", why, cardId);
    }

    /** 补发：旧卡 → 6；新卡同持卡人 / 产品 / 来源 / 起止日，核销次数清零，新卡号。 */
    @Override
    @Transactional
    public CardEntity reissue(long cardId, int version, String reason) {
        String why = requireReason(reason);
        CardEntity old = require(cardId);
        if (!isActiveOrFrozen(old.getStatus())) {
            throw stateError(old.getStatus(), "仅有效或已冻结的卡可以补发");
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getVersion, version)
                .in(CardEntity::getStatus, CardStatus.ACTIVE, CardStatus.FROZEN)
                .set(CardEntity::getStatus, CardStatus.VOID)
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw conflictOrState(cardId, version, "仅有效或已冻结的卡可以补发");
        }
        CardEntity fresh = new CardEntity();
        fresh.setCardNo(CardNumbers.temp());
        fresh.setProductId(old.getProductId());
        fresh.setOrderId(old.getOrderId());
        fresh.setSeqNo(nextSeqNo(old.getOrderId()));
        fresh.setChannelOrderId(old.getChannelOrderId());
        fresh.setChannelId(old.getChannelId());
        fresh.setChannelType(old.getChannelType());
        fresh.setSourceType(old.getSourceType());
        fresh.setHolderId(old.getHolderId());
        fresh.setStatus(old.getStatus()); // 冻结的旧卡补发后新卡同样冻结，冻结原因沿用
        fresh.setFreezeReason(old.getFreezeReason());
        fresh.setRealnameDeadline(old.getRealnameDeadline());
        fresh.setStartDate(old.getStartDate());
        fresh.setExpireDate(old.getExpireDate());
        fresh.setActivateTime(old.getActivateTime());
        fresh.setVerifyCount(0);
        fresh.setVersion(0);
        cardMapper.insert(fresh);
        fresh.setCardNo(CardNumbers.of(fresh.getId(), CardNumbers.yearNow()));
        cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, fresh.getId())
                .set(CardEntity::getCardNo, fresh.getCardNo()));
        auditLog.log("reissue", "card", cardId, Map.of("status", old.getStatus()),
                Map.of("status", CardStatus.VOID, "newCardId", fresh.getId()),
                "补发新卡：旧卡尾号 " + Yq.Masks.tail(old.getCardNo(), 4) + " → 新卡尾号 "
                        + Yq.Masks.tail(fresh.getCardNo(), 4) + "；" + why);
        notifyStatusChanged(old.getHolderId(), old.getCardNo(), "已补发新卡（尾号 "
                + Yq.Masks.tail(fresh.getCardNo(), 4) + "）", why, cardId);
        return fresh;
    }

    /** 换绑：新持卡人经格式校验与一证 N 张校验后替换 holder_id，有效期不变；通知双方。 */
    @Override
    @Transactional
    public void rebind(long cardId, int version, String realName, String idCardNo, String mobile) {
        String name = realName == null ? "" : realName.trim();
        String idNo = idCardNo == null ? "" : idCardNo.trim().toUpperCase();
        String phone = mobile == null ? "" : mobile.trim();
        if (!Yq.IdCards.isValidName(name)) {
            throw new BizException(ErrorCode.ID_FORMAT, "姓名格式有误");
        }
        if (!Yq.IdCards.isValidIdCard(idNo)) {
            throw new BizException(ErrorCode.ID_FORMAT, "身份证号格式或校验位错误");
        }
        if (!Yq.IdCards.isValidMobile(phone)) {
            throw BizException.param("手机号格式有误");
        }
        CardEntity card = require(cardId);
        if (card.getHolderId() == null) {
            throw stateError(card.getStatus(), "待实名的卡无需换绑");
        }
        CardHolderEntity oldHolder = holderMapper.selectById(card.getHolderId());
        CardHolderEntity newHolder = support.lockOrCreateHolder(name, idNo, phone);
        // 一证 N 张：本卡换绑后不再占旧持卡人名额，只看新持卡人现有的卡（本卡若已在其名下则扣除）
        int used = support.countQuotaUsedForUpdate(newHolder.getId());
        if (oldHolder != null && oldHolder.getId().equals(newHolder.getId())) {
            used -= 1;
        }
        if (used >= paramService.getInt("card.per_id_limit")) {
            throw new BizException(ErrorCode.REALNAME_LIMIT);
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getVersion, version)
                .eq(CardEntity::getHolderId, card.getHolderId())
                .set(CardEntity::getHolderId, newHolder.getId())
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw conflictOrState(cardId, version, "卡状态不允许换绑");
        }
        // 审计只写卡号后 4 位与状态，不写姓名 / 证件 / 手机
        auditLog.log("rebind", "card", cardId,
                Map.of("cardNoTail", Yq.Masks.tail(card.getCardNo(), 4), "holderId", String.valueOf(card.getHolderId())),
                Map.of("cardNoTail", Yq.Masks.tail(card.getCardNo(), 4), "holderId", String.valueOf(newHolder.getId())),
                "换绑持卡人：卡号尾号 " + Yq.Masks.tail(card.getCardNo(), 4));
        String tail = Yq.Masks.tail(card.getCardNo(), 4);
        if (oldHolder != null && oldHolder.getOpenid() != null && !oldHolder.getId().equals(newHolder.getId())) {
            notifyService.subscribe("card_status_changed", oldHolder.getOpenid(), "年卡状态变更通知",
                    NotifyService.params("cardNoTail", tail, "action", "已换绑给其他持卡人", "reason", ""),
                    "card", String.valueOf(cardId));
            if (oldHolder.getMobileTail() != null) {
                notifyService.sms("card_status_changed", oldHolder.getMobileTail(),
                        "【阳泉文旅卡】您的年卡（卡号后 4 位 " + tail + "）已换绑给其他持卡人，如有疑问请联系客服 0353-XXXXXXX。",
                        "card", String.valueOf(cardId));
            }
        }
        if (newHolder.getOpenid() != null && (oldHolder == null || !oldHolder.getId().equals(newHolder.getId()))) {
            notifyService.subscribe("card_status_changed", newHolder.getOpenid(), "年卡状态变更通知",
                    NotifyService.params("cardNoTail", tail, "action", "新增一张卡", "reason", ""),
                    "card", String.valueOf(cardId));
        }
    }

    /** 每日 00:10：status=1 且 expire_date < today → 2；分批、可重跑。 */
    @Override
    @Transactional
    public int markExpired(LocalDate today) {
        int total = 0;
        while (true) {
            List<Long> ids = cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                            .select(CardEntity::getId)
                            .eq(CardEntity::getStatus, CardStatus.ACTIVE)
                            .lt(CardEntity::getExpireDate, today)
                            .orderByAsc(CardEntity::getId)
                            .last("LIMIT " + CardConsts.BATCH_SIZE))
                    .stream().map(CardEntity::getId).toList();
            if (ids.isEmpty()) {
                break;
            }
            total += cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                    .in(CardEntity::getId, ids)
                    .eq(CardEntity::getStatus, CardStatus.ACTIVE)
                    .set(CardEntity::getStatus, CardStatus.EXPIRED)
                    .setSql("version = version + 1"));
            if (ids.size() < CardConsts.BATCH_SIZE) {
                break;
            }
        }
        if (total > 0) {
            auditLog.logSystem("card_expired", "card", null, "处理 " + total + " 张");
        }
        return total;
    }

    /** 每日 02:10：兑换码卡领取后超 90 天未实名 → status=6，并调 ChannelSpi 作废兑换码。幂等。 */
    @Override
    @Transactional
    public void voidForUnrealname(long cardId, String reason) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null || card.getStatus() == null || card.getStatus() != CardStatus.PENDING_REALNAME
                || card.getSourceType() == null || card.getSourceType() != CardStatus.SOURCE_REDEEM) {
            return;
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getStatus, CardStatus.PENDING_REALNAME)
                .set(CardEntity::getStatus, CardStatus.VOID)
                .setSql("version = version + 1"));
        if (rows == 0) {
            return;
        }
        channelSpi.voidRedeemCodeByCard(cardId, reason);
        auditLog.logSystem("card_void_unrealname", "card", cardId, reason);
    }

    // ---------- 内部 ----------

    private static boolean isActiveOrFrozen(Integer status) {
        return status != null && (status == CardStatus.ACTIVE || status == CardStatus.FROZEN);
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw BizException.param("原因必填");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > 100) {
            throw BizException.param("原因不能超过 100 字");
        }
        return trimmed;
    }

    private static BizException stateError(Integer status, String allowed) {
        String name = status == null ? "未知" : CardStatus.statusName(status);
        return BizException.param("当前卡状态为「" + name + "」，" + allowed);
    }

    /** 更新影响行数 0：版本号变了 → 版本冲突提示；否则是状态不符。 */
    private BizException conflictOrState(long cardId, int version, String allowed) {
        CardEntity current = cardMapper.selectById(cardId);
        if (current != null && current.getVersion() != null && current.getVersion() != version) {
            return BizException.param(MSG_VERSION_CONFLICT);
        }
        return stateError(current == null ? null : current.getStatus(), allowed);
    }

    /** 同一订单内的下一个卡序号（避开 uk_order_seq）。 */
    private int nextSeqNo(Long orderId) {
        if (orderId == null) {
            return 1;
        }
        Integer max = cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                        .select(CardEntity::getSeqNo)
                        .eq(CardEntity::getOrderId, orderId))
                .stream().map(CardEntity::getSeqNo).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0);
        return max + 1;
    }

    /** 「年卡状态变更通知」：订阅消息 + 短信（receiver 传手机号后 4 位）。 */
    private void notifyStatusChanged(Long holderId, String cardNo, String action, String reason, long cardId) {
        if (holderId == null) {
            return;
        }
        CardHolderEntity holder = holderMapper.selectById(holderId);
        if (holder == null) {
            return;
        }
        String tail = Yq.Masks.tail(cardNo, 4);
        if (holder.getOpenid() != null) {
            notifyService.subscribe("card_status_changed", holder.getOpenid(), "年卡状态变更通知",
                    NotifyService.params("cardNoTail", tail, "action", action, "reason", reason == null ? "" : reason),
                    "card", String.valueOf(cardId));
        }
        if (holder.getMobileTail() != null) {
            notifyService.sms("card_status_changed", holder.getMobileTail(),
                    "【阳泉文旅卡】您的年卡（卡号后 4 位 " + tail + "）" + action + "，如有疑问请联系客服 0353-XXXXXXX。",
                    "card", String.valueOf(cardId));
        }
    }
}
