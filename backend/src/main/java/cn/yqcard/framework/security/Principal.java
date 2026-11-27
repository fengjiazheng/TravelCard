package cn.yqcard.framework.security;

/**
 * 四类登录态（文档 3.6）：持卡人、核销端账号（检票员 / 景区管理员）、工会经办人、后台账号。
 * 每个请求由 {@link AuthFilter} 解析 JWT 后放入 {@link AuthContext}。
 */
public sealed interface Principal permits UserPrincipal, VerifyPrincipal, ChannelPrincipal, AdminPrincipal {
}
