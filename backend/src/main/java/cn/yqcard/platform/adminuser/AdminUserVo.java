package cn.yqcard.platform.adminuser;

import cn.yqcard.platform.admin.AdminUserEntity;

import java.time.LocalDateTime;

/** 后台账号（#96）。 */
public record AdminUserVo(Long id, String name, String account, String roleCode, String roleName, Integer status,
                          LocalDateTime lastLoginTime) {

    public static AdminUserVo of(AdminUserEntity e) {
        return new AdminUserVo(e.getId(), e.getName(), e.getAccount(), e.getRoleCode(), roleName(e.getRoleCode()),
                e.getStatus(), e.getLastLoginTime());
    }

    public static String roleName(String roleCode) {
        if (roleCode == null) {
            return null;
        }
        return switch (roleCode) {
            case cn.yqcard.platform.admin.AdminUserService.ROLE_SUPER_ADMIN -> "超级管理员";
            case cn.yqcard.platform.admin.AdminUserService.ROLE_OPERATOR -> "运营专员";
            case cn.yqcard.platform.admin.AdminUserService.ROLE_FINANCE -> "财务";
            default -> roleCode;
        };
    }
}
