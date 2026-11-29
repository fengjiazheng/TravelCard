package cn.yqcard.verify.support;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 请求辅助。【基座文件，只读】
 */
public final class Ips {
    private Ips() {
    }

    /** 当前请求的客户端 IP：优先 X-Forwarded-For 的第一段，否则 remoteAddr；无请求上下文（定时任务等）返回 null。 */
    public static String current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
        }
        return null;
    }
}
