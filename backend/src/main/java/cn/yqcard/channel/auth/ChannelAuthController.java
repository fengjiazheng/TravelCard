package cn.yqcard.channel.auth;

import cn.yqcard.channel.auth.dto.ChannelLoginCmd;
import cn.yqcard.channel.auth.dto.ChannelSmsCmd;
import cn.yqcard.channel.auth.vo.ChannelLoginVo;
import cn.yqcard.channel.auth.vo.ChannelSmsVo;
import cn.yqcard.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工会 H5 · 登录（文档 7.2.3 #37、#38）。两个路径在 AuthFilter 的公开白名单里。
 */
@RestController
@RequestMapping("/api/v1/channel")
@Validated
public class ChannelAuthController {
    private final ChannelAuthService channelAuthService;

    public ChannelAuthController(ChannelAuthService channelAuthService) {
        this.channelAuthService = channelAuthService;
    }

    /** #37 发送验证码 → {ok, resendAfter}。 */
    @PostMapping("/sms")
    public ApiResponse<ChannelSmsVo> sms(@RequestBody @Valid ChannelSmsCmd cmd, HttpServletRequest request) {
        int resendAfter = channelAuthService.sendSms(cmd.mobile(), cmd.inviteCode(), request.getRemoteAddr());
        return ApiResponse.ok(new ChannelSmsVo(true, resendAfter));
    }

    /** #38 登录 → {token, expiresIn, channelName, contactName}。 */
    @PostMapping("/login")
    public ApiResponse<ChannelLoginVo> login(@RequestBody @Valid ChannelLoginCmd cmd) {
        return ApiResponse.ok(channelAuthService.login(cmd.mobile(), cmd.smsCode(), cmd.inviteCode()));
    }
}
