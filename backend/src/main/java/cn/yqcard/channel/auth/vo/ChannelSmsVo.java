package cn.yqcard.channel.auth.vo;

/** 发送验证码结果（接口 #37）。 */
public record ChannelSmsVo(boolean ok, int resendAfter) {
}
