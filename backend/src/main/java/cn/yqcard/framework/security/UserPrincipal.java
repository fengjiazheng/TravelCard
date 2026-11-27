package cn.yqcard.framework.security;

/** 持卡人：小程序微信登录。 */
public record UserPrincipal(long userId, String openid) implements Principal {
}
