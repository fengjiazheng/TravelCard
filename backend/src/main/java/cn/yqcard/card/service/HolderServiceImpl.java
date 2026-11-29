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
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** {@link HolderService} 实现：实名并激活（文档 5.4.2 一证两卡的并发控制）。 */
@Service
public class HolderServiceImpl implements HolderService {

    private final CardMapper cardMapper;
    private final CardHolderMapper holderMapper;
    private final CardHolderSupport support;
    private final CryptoService crypto;
    private final ParamService paramService;
    private final NotifyService notifyService;

    public HolderServiceImpl(CardMapper cardMapper, CardHolderMapper holderMapper, CardHolderSupport support,
                             CryptoService crypto, ParamService paramService, NotifyService notifyService) {
        this.cardMapper = cardMapper;
        this.holderMapper = holderMapper;
        this.support = support;
        this.crypto = crypto;
        this.paramService = paramService;
        this.notifyService = notifyService;
    }

    @Override
    public CardHolderEntity findHolder(long holderId) {
        return holderMapper.selectById(holderId);
    }

    @Override
    public List<CardHolderEntity> listByOpenid(String openid) {
        return holderMapper.selectList(new LambdaQueryWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getOpenid, openid)
                .orderByDesc(CardHolderEntity::getUpdateTime)
                .orderByDesc(CardHolderEntity::getId));
    }

    @Override
    @Transactional
    public RealnameResult realname(long cardId, long userId, String openid, RealnameCmd cmd) {
        // 1 卡归属 + 状态
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException(ErrorCode.CARD_NOT_FOUND);
        }
        if (!support.isOwned(card, userId, openid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        if (card.getStatus() != null && card.getStatus() == CardStatus.REFUNDED) {
            throw new BizException(ErrorCode.CARD_REFUNDED);
        }
        if (card.getStatus() != null && card.getStatus() == CardStatus.VOID) {
            throw new BizException(ErrorCode.CARD_VOID);
        }
        if (card.getStatus() == null || card.getStatus() != CardStatus.PENDING_REALNAME) {
            throw BizException.param("该卡已实名，无需重复提交");
        }
        // 2 格式
        String name = cmd.realName() == null ? "" : cmd.realName().trim();
        String idCardNo = cmd.idCardNo() == null ? "" : cmd.idCardNo().trim().toUpperCase();
        String mobile = cmd.mobile() == null ? "" : cmd.mobile().trim();
        if (!Yq.IdCards.isValidName(name)) {
            throw new BizException(ErrorCode.ID_FORMAT, "姓名格式有误");
        }
        if (!Yq.IdCards.isValidIdCard(idCardNo)) {
            throw new BizException(ErrorCode.ID_FORMAT, "身份证号格式或校验位错误");
        }
        if (!Yq.IdCards.isValidMobile(mobile)) {
            throw BizException.param("手机号格式有误");
        }
        // 3 实名行（行锁 + 唯一索引）
        CardHolderEntity holder = support.lockOrCreateHolder(name, idCardNo, mobile);
        // 4 一证 N 张（有效 / 冻结 / 审核中占名额；已过期 / 已退款 / 已作废不占）
        if (support.countQuotaUsedForUpdate(holder.getId()) >= paramService.getInt("card.per_id_limit")) {
            throw new BizException(ErrorCode.REALNAME_LIMIT);
        }
        boolean student = card.getChannelType() != null && card.getChannelType() == CardStatus.CHANNEL_STUDENT;
        if (student) {
            Long otherStudent = cardMapper.selectCount(new LambdaQueryWrapper<CardEntity>()
                    .eq(CardEntity::getHolderId, holder.getId())
                    .eq(CardEntity::getChannelType, CardStatus.CHANNEL_STUDENT)
                    .in(CardEntity::getStatus, CardStatus.QUOTA_STATUSES));
            if (otherStudent != null && otherStudent > 0) {
                throw BizException.param("同一证件限 1 张学生卡");
            }
        }
        // 5 更新卡（乐观锁：带 version 条件，影响行数 0 即卡状态已变）
        LocalDate today = Yq.today();
        LambdaUpdateWrapper<CardEntity> cardUpdate = new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getStatus, CardStatus.PENDING_REALNAME)
                .eq(CardEntity::getVersion, card.getVersion())
                .set(CardEntity::getHolderId, holder.getId())
                .set(CardEntity::getActivateTime, Yq.now())
                .setSql("version = version + 1");
        if (student) {
            cardUpdate.set(CardEntity::getStatus, CardStatus.VERIFYING);
        } else {
            cardUpdate.set(CardEntity::getStatus, CardStatus.ACTIVE)
                    .set(CardEntity::getStartDate, today)
                    .set(CardEntity::getExpireDate, Yq.expireDateOf(today));
        }
        if (cardMapper.update(null, cardUpdate) == 0) {
            throw BizException.param("数据已变更，请刷新后重试");
        }
        // 6 实名行写回：姓名 / 手机（明文与库里不同才更新密文）、openid、auth_status = 1、auth_time = now
        boolean nameChanged = !name.equals(support.decryptName(holder));
        boolean mobileChanged = !mobile.equals(support.decryptMobile(holder));
        LambdaUpdateWrapper<CardHolderEntity> holderUpdate = new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holder.getId())
                .set(CardHolderEntity::getOpenid, openid)
                .set(CardHolderEntity::getAuthStatus, CardStatus.AUTH_AGREED)
                .set(CardHolderEntity::getAuthTime, Yq.now());
        if (nameChanged) {
            holderUpdate.set(CardHolderEntity::getRealName, crypto.encrypt(name));
        }
        if (mobileChanged) {
            holderUpdate.set(CardHolderEntity::getMobile, crypto.encrypt(mobile))
                    .set(CardHolderEntity::getMobileTail, Yq.Masks.tail(mobile, 4));
        }
        if (student) {
            // 实名即进入待审队列，避免「审核中但永远没上传照片」的悬空状态
            holderUpdate.set(CardHolderEntity::getVerifyStatus, CardStatus.VERIFY_PENDING);
        }
        holderMapper.update(null, holderUpdate);
        // 7 通知
        String cardNoTail = Yq.Masks.tail(card.getCardNo(), 4);
        if (student) {
            notifyService.subscribe("student_verify_required", openid, "实名成功，请上传学生证",
                    NotifyService.params("cardNoTail", cardNoTail), "card", String.valueOf(cardId));
            return new RealnameResult(CardStatus.VERIFYING, null, null, true);
        }
        notifyService.subscribe("card_activated", openid, "年卡激活通知",
                NotifyService.params("cardNoTail", cardNoTail, "expireDate", Yq.expireDateOf(today).toString()),
                "card", String.valueOf(cardId));
        return new RealnameResult(CardStatus.ACTIVE, today, Yq.expireDateOf(today), false);
    }
}
