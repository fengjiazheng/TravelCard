package cn.yqcard.framework.security;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;

/**
 * 当前请求的登录态（ThreadLocal，由 {@link AuthFilter} 设置与清理）。
 *
 * <p>控制器里直接调用 {@code AuthContext.user()} / {@code AuthContext.verify()} /
 * {@code AuthContext.channel()} / {@code AuthContext.admin()}：类型不符时抛 2001（未登录）或 2002（无权限）。
 */
public final class AuthContext {
    private static final ThreadLocal<Principal> HOLDER = new ThreadLocal<>();

    private AuthContext() {
    }

    static void set(Principal principal) {
        HOLDER.set(principal);
    }

    static void clear() {
        HOLDER.remove();
    }

    /** 当前登录态；没有则抛 2001。 */
    public static Principal current() {
        Principal p = HOLDER.get();
        if (p == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return p;
    }

    /** 当前登录态；没有则返回 null（定时任务、内部调用等场景使用）。 */
    public static Principal currentOrNull() {
        return HOLDER.get();
    }

    public static UserPrincipal user() {
        return expect(UserPrincipal.class, ErrorCode.UNAUTHORIZED);
    }

    public static VerifyPrincipal verify() {
        return expect(VerifyPrincipal.class, ErrorCode.UNAUTHORIZED);
    }

    public static ChannelPrincipal channel() {
        return expect(ChannelPrincipal.class, ErrorCode.UNAUTHORIZED);
    }

    public static AdminPrincipal admin() {
        return expect(AdminPrincipal.class, ErrorCode.UNAUTHORIZED);
    }

    private static <T extends Principal> T expect(Class<T> type, ErrorCode code) {
        Principal p = HOLDER.get();
        if (!type.isInstance(p)) {
            throw new BizException(p == null ? ErrorCode.UNAUTHORIZED : ErrorCode.FORBIDDEN);
        }
        return type.cast(p);
    }
}
