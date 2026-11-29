package cn.yqcard.card.controller;

import cn.yqcard.card.dto.CardDtos.DeleteApplyReq;
import cn.yqcard.card.dto.CardDtos.RequestIdReq;
import cn.yqcard.card.privacy.HolderPrivacyService;
import cn.yqcard.card.vo.CardVos.DeleteApplyVo;
import cn.yqcard.card.vo.CardVos.HolderPrivacyVo;
import cn.yqcard.card.vo.CardVos.RevokeVo;
import cn.yqcard.card.vo.CardVos.SmsIssueVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 用户端 U15 个人信息与隐私：#20 查看、#21 撤回授权、#22 申请删除，以及 #22 的发码入口。 */
@RestController
@RequestMapping("/api/v1/holder/privacy")
public class HolderPrivacyController {
    private final HolderPrivacyService privacyService;

    public HolderPrivacyController(HolderPrivacyService privacyService) {
        this.privacyService = privacyService;
    }

    /** #20 个人信息（全部脱敏）。 */
    @GetMapping
    public ApiResponse<HolderPrivacyVo> view() {
        return ApiResponse.ok(privacyService.view(AuthContext.user().openid()));
    }

    /** #21 撤回个人信息授权。 */
    @PostMapping("/revoke")
    public ApiResponse<RevokeVo> revoke(@RequestBody RequestIdReq req) {
        requireRequestId(req);
        return ApiResponse.ok(privacyService.revoke(AuthContext.user().openid()));
    }

    /** #22 申请删除个人信息（需短信验证码）。 */
    @PostMapping("/delete-apply")
    public ApiResponse<DeleteApplyVo> deleteApply(@RequestBody DeleteApplyReq req) {
        if (req.requestId() == null || req.requestId().isBlank()) {
            throw BizException.param("requestId 必填");
        }
        if (req.smsCode() == null || req.smsCode().isBlank()) {
            throw BizException.param("验证码必填");
        }
        return ApiResponse.ok(privacyService.applyDelete(AuthContext.user().openid(), req.smsCode()));
    }

    /** 脚手架补充接口：给实名行手机号发送删除申请验证码。 */
    @PostMapping("/sms")
    public ApiResponse<SmsIssueVo> sms(@RequestBody RequestIdReq req) {
        requireRequestId(req);
        return ApiResponse.ok(privacyService.issueSms(AuthContext.user().openid(), currentIp()));
    }

    private static void requireRequestId(RequestIdReq req) {
        if (req == null || req.requestId() == null || req.requestId().isBlank()) {
            throw BizException.param("requestId 必填");
        }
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
