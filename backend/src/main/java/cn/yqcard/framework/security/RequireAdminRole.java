package cn.yqcard.framework.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 后台接口的角色要求（文档 3.7 权限点清单）。可加在 Controller 类或方法上；SUPER_ADMIN 恒通过。
 * 例：{@code @RequireAdminRole({"FINANCE"})} 表示只有财务与超管可调用。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireAdminRole {
    /** 允许的后台角色 code：OPERATOR / FINANCE / SUPER_ADMIN。 */
    String[] value();
}
