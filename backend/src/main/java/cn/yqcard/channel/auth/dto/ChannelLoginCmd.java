package cn.yqcard.channel.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** 验证码登录（接口 #38）。 */
public record ChannelLoginCmd(
        @NotBlank(message = "必填") String mobile,
        @NotBlank(message = "必填") String smsCode,
        @NotBlank(message = "必填") String inviteCode) {
}
