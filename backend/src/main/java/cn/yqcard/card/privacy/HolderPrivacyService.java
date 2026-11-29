package cn.yqcard.card.privacy;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.service.HolderService;
import cn.yqcard.card.vo.CardVos.DeleteApplyVo;
import cn.yqcard.card.vo.CardVos.HolderPrivacyVo;
import cn.yqcard.card.vo.CardVos.RevokeVo;
import cn.yqcard.card.vo.CardVos.SmsIssueVo;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.sms.SmsService;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 个人信息与隐私（#20 查看、#21 撤回授权、#22 申请删除、发码）。U15。 */
@Service
public class HolderPrivacyService {
    /** 发码接口返回的有效期（秒），与 SmsService 的 5 分钟一致。 */
    private static final int SMS_TTL_SECONDS = 300;

    private final HolderService holderService;
    private final CardHolderMapper holderMapper;
    private final CryptoService crypto;
    private final SmsService smsService;
    private final AuditLogService auditLog;

    public HolderPrivacyService(HolderService holderService, CardHolderMapper holderMapper, CryptoService crypto,
                          SmsService smsService, AuditLogService auditLog) {
        this.holderService = holderService;
        this.holderMapper = holderMapper;
        this.crypto = crypto;
        this.smsService = smsService;
        this.auditLog = auditLog;
    }

    /** #20：取该 openid 最新一条实名行；没有实名行时各字段为 null。 */
    public HolderPrivacyVo view(String openid) {
        CardHolderEntity holder = latest(openid);
        if (holder == null) {
            return new HolderPrivacyVo(null, null, null, null, null, null, null, null);
        }
        String idCard = crypto.decrypt(holder.getIdCardEnc());
        String mobile = crypto.decrypt(holder.getMobile());
        // 表里没有「用户协议同意时间」列，实名时两项协议必须同时勾选 → agreementTime 与 authTime 相同
        return new HolderPrivacyVo(Yq.Masks.name(crypto.decrypt(holder.getRealName())),
                Yq.Masks.idCard(holder.getIdCardHead(), holder.getIdCardTail()),
                Yq.Masks.mobile(mobile), holder.getHolderType(), holder.getAuthStatus(), holder.getAuthTime(),
                holder.getDeleteStatus(), holder.getAuthTime());
    }

    /** #21：该 openid 的全部实名行 auth_status = 0（名下卡暂停核销，状态不变）。 */
    @Transactional
    public RevokeVo revoke(String openid) {
        List<CardHolderEntity> holders = holderService.listByOpenid(openid);
        if (holders.isEmpty()) {
            throw BizException.param("请先完成实名认证");
        }
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .in(CardHolderEntity::getId, holders.stream().map(CardHolderEntity::getId).toList())
                .set(CardHolderEntity::getAuthStatus, CardStatus.AUTH_REVOKED)
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
        for (CardHolderEntity h : holders) {
            auditLog.log("privacy_revoke", "card_holder", h.getId(), null, null, "撤回个人信息授权");
        }
        return new RevokeVo(CardStatus.AUTH_REVOKED);
    }

    /** #22：短信验证码校验通过后，全部实名行 delete_status = 1。 */
    @Transactional
    public DeleteApplyVo applyDelete(String openid, String smsCode) {
        CardHolderEntity holder = latest(openid);
        if (holder == null) {
            throw BizException.param("请先完成实名认证");
        }
        String mobile = crypto.decrypt(holder.getMobile());
        smsService.verify(SmsService.SCENE_PRIVACY_DELETE, mobile, smsCode);
        List<CardHolderEntity> holders = holderService.listByOpenid(openid);
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .in(CardHolderEntity::getId, holders.stream().map(CardHolderEntity::getId).toList())
                .set(CardHolderEntity::getDeleteStatus, CardStatus.DELETE_APPLYING)
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
        for (CardHolderEntity h : holders) {
            auditLog.log("privacy_delete_apply", "card_holder", h.getId(), null, null, "申请删除个人信息");
        }
        return new DeleteApplyVo(CardStatus.DELETE_APPLYING);
    }

    /** 补充接口：给实名行手机号发删除申请验证码。 */
    public SmsIssueVo issueSms(String openid, String ip) {
        CardHolderEntity holder = latest(openid);
        if (holder == null) {
            throw BizException.param("请先完成实名认证");
        }
        smsService.issue(SmsService.SCENE_PRIVACY_DELETE, crypto.decrypt(holder.getMobile()), ip);
        return new SmsIssueVo(SMS_TTL_SECONDS);
    }

    private CardHolderEntity latest(String openid) {
        List<CardHolderEntity> holders = holderService.listByOpenid(openid);
        return holders.isEmpty() ? null : holders.get(0);
    }
}
