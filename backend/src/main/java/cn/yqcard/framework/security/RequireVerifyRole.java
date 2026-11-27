package cn.yqcard.framework.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 核销端接口的最低角色：1 检票员（默认，可不标），2 景区管理员（结算对账等）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireVerifyRole {
    int value() default 1;
}
