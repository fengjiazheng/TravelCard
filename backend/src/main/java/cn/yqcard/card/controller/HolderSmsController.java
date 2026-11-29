package cn.yqcard.card.controller;

import cn.yqcard.card.vo.CardVos.SmsIssueVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.sms.SmsService;
import cn.yqcard.framework.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;

/**
 * 脚手架补充接口：用户端发送短信验证码（持卡人登录态）。
 *
 * <p>文档 7.2.1 只定义了「验证码必填」的 #10 实名、#22 注销，没有定义发码入口。小程序 U4 实名页
 * （未用微信手机号组件时）和 U15 注销申请都要先拿验证码，所以补这个接口：
 * <pre>
 * POST /api/v1/sms/send { mobile, scene: "realname" | "privacy_delete", requestId } → { expiresIn }
 * </pre>
 * 频控沿用 {@link SmsService}：同一手机号同场景 1 次 / 分钟、10 次 / 天；mock 环境验证码固定 123456。
 * {@code scene=privacy_delete} 且未传 {@code mobile} 时，发给该用户最新实名行的手机号（与 #22 的校验对象一致）。
 */
@RestController
@RequestMapping("/api/v1")
public class HolderSmsController {
    /** 本接口允许的场景：发码和校验必须用同一个场景名。 */
    static final String SCENE_REALNAME = "realname";
    static final Set<String> SCENES = Set.of(SCENE_REALNAME, SmsService.SCENE_PRIVACY_DELETE);
    /** 与 HolderPrivacyService.issueSms 保持一致。 */
    private static final int SMS_TTL_SECONDS = 300;

    private final SmsService smsService;
    private final cn.yqcard.card.service.HolderService holderService;
    private final cn.yqcard.platform.crypto.CryptoService crypto;

    public HolderSmsController(SmsService smsService, cn.yqcard.card.service.HolderService holderService,
                               cn.yqcard.platform.crypto.CryptoService crypto) {
        this.smsService = smsService;
        this.holderService = holderService;
        this.crypto = crypto;
    }

    public record SmsSendReq(String mobile, String scene, String requestId) {
        @Override
        public String toString() {
            return "SmsSendReq[***]";
        }
    }

    @PostMapping("/sms/send")
    public ApiResponse<SmsIssueVo> send(@RequestBody SmsSendReq req) {
        AuthContext.user();
        if (req == null || req.scene() == null || !SCENES.contains(req.scene())) {
            throw BizException.param("scene 只能是 realname 或 privacy_delete");
        }
        if (req.requestId() == null || req.requestId().isBlank()) {
            throw BizException.param("requestId 必填");
        }
        String mobile = req.mobile() == null ? null : req.mobile().trim();
        if (mobile == null || mobile.isBlank()) {
            // 不传手机号：只允许注销场景，发给该用户最新实名行绑定的手机号
            if (!SmsService.SCENE_PRIVACY_DELETE.equals(req.scene())) {
                throw BizException.param("手机号必填");
            }
            var holders = holderService.listByOpenid(AuthContext.user().openid());
            if (holders.isEmpty()) {
                throw BizException.param("请先完成实名认证");
            }
            mobile = crypto.decrypt(holders.get(0).getMobile());
        }
        if (!Yq.IdCards.isValidMobile(mobile)) {
            throw BizException.param("手机号格式错误");
        }
        smsService.issue(req.scene(), mobile, currentIp());
        return ApiResponse.ok(new SmsIssueVo(SMS_TTL_SECONDS));
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
        }
        return null;
    }
}
