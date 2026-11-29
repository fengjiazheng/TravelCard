package cn.yqcard.channel.auth;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.auth.vo.ChannelLoginVo;
import cn.yqcard.channel.registry.ChannelEntity;
import cn.yqcard.channel.registry.ChannelService;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.JwtSupport;
import cn.yqcard.platform.sms.SmsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 工会经办人登录（文档 4.3 G0）：手机号验证码 + 邀请码。
 *
 * <p>校验顺序：邀请码 → 单位启用 → 手机号须是该单位建档的经办人手机号 → 验证码。
 * 手机号与验证码明文不进日志。
 */
@Slf4j
@Service
public class ChannelAuthService {
    /** 「获取验证码」按钮的倒计时（秒），与 SmsService 的 1 次 / 分钟频控一致。 */
    public static final int RESEND_AFTER_SECONDS = 60;

    private final ChannelService channelService;
    private final SmsService smsService;
    private final JwtSupport jwtSupport;
    private final YqProperties properties;

    public ChannelAuthService(ChannelService channelService, SmsService smsService, JwtSupport jwtSupport,
                              YqProperties properties) {
        this.channelService = channelService;
        this.smsService = smsService;
        this.jwtSupport = jwtSupport;
        this.properties = properties;
    }

    /** 发送验证码（#37）；频控由 SmsService 负责（1 次 / 分钟、10 次 / 天，不满足抛 1001）。 */
    public int sendSms(String mobile, String inviteCode, String ip) {
        String normalizedMobile = requireMobile(mobile);
        ChannelEntity channel = requireChannel(inviteCode);
        requireEnabled(channel);
        requireContact(channel, normalizedMobile);
        smsService.issue(SmsService.SCENE_CHANNEL_LOGIN, normalizedMobile, ip);
        log.info("工会登录验证码已发送 channelId={} mobileTail={}", channel.getId(),
                Yq.Masks.tail(normalizedMobile, 4));
        return RESEND_AFTER_SECONDS;
    }

    /** 验证码登录（#38）：签发 7 天 token，claims 含 channelId。 */
    public ChannelLoginVo login(String mobile, String smsCode, String inviteCode) {
        if (smsCode == null || smsCode.isBlank()) {
            throw BizException.param("smsCode 必填");
        }
        String normalizedMobile = requireMobile(mobile);
        ChannelEntity channel = requireChannel(inviteCode);
        requireEnabled(channel);
        requireContact(channel, normalizedMobile);
        // 错误或过期抛 2003
        smsService.verify(SmsService.SCENE_CHANNEL_LOGIN, normalizedMobile, smsCode);
        String token = jwtSupport.issueChannel(channel.getId(), channel.getChannelName());
        String contactName = channel.getContactName() == null ? "" : Yq.Masks.name(channel.getContactName());
        log.info("工会经办人登录成功 channelId={}", channel.getId());
        return new ChannelLoginVo(token, properties.getJwt().getChannelTtlHours() * 3600,
                channel.getChannelName(), contactName);
    }

    private static String requireMobile(String mobile) {
        if (mobile == null || mobile.isBlank()) {
            throw BizException.param("mobile 必填");
        }
        String m = mobile.trim();
        if (!Yq.IdCards.isValidMobile(m)) {
            throw BizException.param("手机号格式错误");
        }
        return m;
    }

    private ChannelEntity requireChannel(String inviteCode) {
        if (inviteCode == null || inviteCode.isBlank()) {
            throw BizException.param("inviteCode 必填");
        }
        return channelService.findByInviteCode(inviteCode.trim())
                .orElseThrow(() -> BizException.param("链接无效，请联系运营"));
    }

    private static void requireEnabled(ChannelEntity channel) {
        if (channel.getStatus() == null || channel.getStatus() != ChannelStatus.CHANNEL_ENABLED) {
            throw BizException.param("单位已停用，请联系运营");
        }
    }

    private void requireContact(ChannelEntity channel, String mobile) {
        if (channelService.findByMobile(mobile)
                .filter(c -> c.getId().equals(channel.getId()))
                .isEmpty()) {
            throw BizException.param("该手机号未开通，请联系运营");
        }
    }
}
