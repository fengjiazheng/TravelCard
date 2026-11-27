package cn.yqcard.framework.security;

/** 后台账号。roleCode：SUPER_ADMIN / OPERATOR / FINANCE。 */
public record AdminPrincipal(long adminId, String account, String name, String roleCode,
                             int tokenVersion) implements Principal {
}
