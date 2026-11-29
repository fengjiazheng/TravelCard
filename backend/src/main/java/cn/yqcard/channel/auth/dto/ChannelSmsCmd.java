package cn.yqcard.channel.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** 发送登录验证码（接口 #37）。 */
public record ChannelSmsCmd(
        @NotBlank(message = "必填") String mobile,
        @NotBlank(message = "必填") String inviteCode) {
}
