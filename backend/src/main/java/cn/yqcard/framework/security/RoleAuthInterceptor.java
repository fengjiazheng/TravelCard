package cn.yqcard.framework.security;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 方法级角色校验：
 * <ul>
 *   <li>{@link RequireAdminRole}：后台接口的角色要求，SUPER_ADMIN 恒通过；</li>
 *   <li>{@link RequireVerifyRole}：核销端接口的最低角色（1 检票员，2 景区管理员）。</li>
 * </ul>
 * 不满足时写回 HTTP 200 + code 2002。
 */
@Component
public class RoleAuthInterceptor implements HandlerInterceptor {
    public static final String SUPER_ADMIN = "SUPER_ADMIN";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        try {
            checkAdminRole(handlerMethod);
            checkVerifyRole(handlerMethod);
            return true;
        } catch (BizException e) {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            String msg = e.getMessage() == null ? "" : e.getMessage()
                    .replace("\\", "\\\\").replace("\"", "\\\"");
            String body = "{\"code\":" + e.code() + ",\"msg\":\"" + msg + "\",\"data\":null,\"traceId\":\""
                    + org.slf4j.MDC.get("traceId") + "\"}";
            response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            return false;
        }
    }

    private static void checkAdminRole(HandlerMethod handlerMethod) {
        RequireAdminRole adminRole = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getMethod(), RequireAdminRole.class);
        if (adminRole == null) {
            adminRole = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getBeanType(), RequireAdminRole.class);
        }
        if (adminRole != null) {
            AdminPrincipal admin = AuthContext.admin();
            Set<String> allowed = Set.of(adminRole.value());
            if (!allowed.contains(admin.roleCode()) && !SUPER_ADMIN.equals(admin.roleCode())) {
                throw new BizException(ErrorCode.FORBIDDEN);
            }
        }
    }

    private static void checkVerifyRole(HandlerMethod handlerMethod) {
        RequireVerifyRole verifyRole = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getMethod(), RequireVerifyRole.class);
        if (verifyRole == null) {
            verifyRole = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getBeanType(), RequireVerifyRole.class);
        }
        if (verifyRole != null) {
            VerifyPrincipal verify = AuthContext.verify();
            if (verify.role() < verifyRole.value()) {
                throw new BizException(ErrorCode.FORBIDDEN);
            }
        }
    }
}
