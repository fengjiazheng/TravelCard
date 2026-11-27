package cn.yqcard.framework.security;

/**
 * 核销端账号。role：1 检票员，2 景区管理员；merchantId 为绑定的唯一景区，服务端一律以此为准。
 */
public record VerifyPrincipal(long accountId, long merchantId, int role, String account, String realName,
                              int tokenVersion) implements Principal {
}
