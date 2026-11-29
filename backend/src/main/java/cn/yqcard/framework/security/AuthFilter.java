package cn.yqcard.framework.security;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 按路径前缀决定登录态类型，并解析 JWT（规则见开发文档 7.1「鉴权」）。
 *
 * <pre>
 * /api/v1/admin/**            后台账号 token（角色由 @RequireAdminRole 细分）
 * /api/v1/verify/**  /api/v1/settle/**   核销端 token（检票员 / 景区管理员）
 * /api/v1/channel/**          工会经办人 token（/channel/sms、/channel/login 除外）
 * 其余 /api/v1/**              持卡人 token；产品与景区的 GET、支付回调、健康检查、dev 接口为公开
 * /api/v1/upload               四类登录态任一即可（文档 #98：学生证、合同、付款凭证、商户图片都走这里）
 * </pre>
 * 缺 token / token 无效统一返回 HTTP 200 + code 2001。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {
    private static final List<String> PUBLIC_EXACT = List.of(
            "/api/v1/auth/login",
            "/api/v1/verify/login",
            "/api/v1/channel/sms",
            "/api/v1/channel/login",
            "/api/v1/pay/notify",
            "/api/v1/health",
            "/api/v1/admin/auth/login");
    private static final List<String> PUBLIC_PREFIX = List.of("/api/v1/dev/", "/files/");
    /** 持卡人端可匿名浏览的 GET 接口（产品、景区）。 */
    private static final List<String> PUBLIC_GET_PREFIX = List.of("/api/v1/products", "/api/v1/merchants");
    /** 四类登录态任一即可访问的接口：按 token 自身的 audience 解析。 */
    private static final List<String> ANY_AUTH_EXACT = List.of("/api/v1/upload");
    private static final List<String> AUDIENCES = List.of(
            JwtSupport.AUD_USER, JwtSupport.AUD_VERIFY, JwtSupport.AUD_CHANNEL, JwtSupport.AUD_ADMIN);

    private final JwtSupport jwtSupport;
    private final TokenRevocationRegistry revocations;

    public AuthFilter(JwtSupport jwtSupport, TokenRevocationRegistry revocations) {
        this.jwtSupport = jwtSupport;
        this.revocations = revocations;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/v1/") || isPublic(request, path)) {
            chain.doFilter(request, response);
            return;
        }
        String audience = audienceFor(path);
        String token = bearer(request);
        if (token == null) {
            reject(response);
            return;
        }
        try {
            Parsed parsed = audience == null
                    ? parseAnyAudience(token)
                    : new Parsed(audience, jwtSupport.parse(audience, token));
            AuthContext.set(toPrincipal(parsed.audience(), parsed.claims()));
        } catch (BizException e) {
            reject(response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            AuthContext.clear();
        }
    }

    /** 逐类登录态试解；四类都不符抛 2001（与单一 audience 解析失败的口径一致）。 */
    private Parsed parseAnyAudience(String token) {
        for (String audience : AUDIENCES) {
            try {
                return new Parsed(audience, jwtSupport.parse(audience, token));
            } catch (BizException e) {
                // 换下一类登录态再试
            }
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    private record Parsed(String audience, Claims claims) {
    }

    static String audienceFor(String path) {
        if (ANY_AUTH_EXACT.contains(path)) {
            return null;
        }
        if (path.startsWith("/api/v1/admin/")) {
            return JwtSupport.AUD_ADMIN;
        }
        // 提交核销是 POST /api/v1/verify（#27），路径本身不带尾斜杠
        if (path.equals("/api/v1/verify") || path.startsWith("/api/v1/verify/")
                || path.startsWith("/api/v1/settle/")) {
            return JwtSupport.AUD_VERIFY;
        }
        if (path.startsWith("/api/v1/channel/")) {
            return JwtSupport.AUD_CHANNEL;
        }
        return JwtSupport.AUD_USER;
    }

    private boolean isPublic(HttpServletRequest request, String path) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (PUBLIC_EXACT.contains(path) || PUBLIC_PREFIX.stream().anyMatch(path::startsWith)) {
            return true;
        }
        return "GET".equalsIgnoreCase(request.getMethod())
                && PUBLIC_GET_PREFIX.stream().anyMatch(path::startsWith);
    }

    private Principal toPrincipal(String audience, Claims claims) {
        long subject = Long.parseLong(claims.getSubject());
        int tv = claims.get("tv", Integer.class) == null ? 0 : claims.get("tv", Integer.class);
        switch (audience) {
            case JwtSupport.AUD_VERIFY -> {
                if (revocations.isRevoked(audience, subject, tv)) {
                    throw new BizException(ErrorCode.UNAUTHORIZED);
                }
                return new VerifyPrincipal(subject,
                        claims.get("merchantId", Long.class),
                        claims.get("role", Integer.class),
                        claims.get("account", String.class),
                        claims.get("realName", String.class),
                        tv);
            }
            case JwtSupport.AUD_CHANNEL -> {
                return new ChannelPrincipal(subject, claims.get("channelName", String.class));
            }
            case JwtSupport.AUD_ADMIN -> {
                if (revocations.isRevoked(audience, subject, tv)) {
                    throw new BizException(ErrorCode.UNAUTHORIZED);
                }
                return new AdminPrincipal(subject,
                        claims.get("account", String.class),
                        claims.get("name", String.class),
                        claims.get("role", String.class),
                        tv);
            }
            default -> {
                return new UserPrincipal(subject, claims.get("openid", String.class));
            }
        }
    }

    private static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        String token = header.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    static void reject(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        response.getOutputStream().write(
                "{\"code\":2001,\"msg\":\"未登录或登录已失效\",\"data\":null}".getBytes(StandardCharsets.UTF_8));
    }
}
