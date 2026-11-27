package cn.yqcard.framework.security;

/** 工会经办人：手机号验证码登录，只能访问本单位团购单。 */
public record ChannelPrincipal(long channelId, String channelName) implements Principal {
}
