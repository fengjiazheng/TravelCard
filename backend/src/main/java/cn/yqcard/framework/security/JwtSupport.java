package cn.yqcard.framework.security;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.YqProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

/**
 * JWT 签发与校验。audience 取值：user / verify / channel / admin；四类 token 互不通用。
 */
@Component
public class JwtSupport {
    public static final String AUD_USER = "user";
    public static final String AUD_VERIFY = "verify";
    public static final String AUD_CHANNEL = "channel";
    public static final String AUD_ADMIN = "admin";

    private final SecretKey key;
    private final YqProperties properties;

    public JwtSupport(YqProperties properties) {
        this.properties = properties;
        this.key = Keys.hmacShaKeyFor(properties.getJwt().getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String issueUser(long userId, String openid) {
        return issue(AUD_USER, String.valueOf(userId), Map.of("openid", openid));
    }

    public String issueVerify(long accountId, long merchantId, int role, String account, String realName,
                             int tokenVersion) {
        return issue(AUD_VERIFY, String.valueOf(accountId), Map.of(
                "merchantId", merchantId,
                "role", role,
                "account", account,
                "realName", realName,
                "tv", tokenVersion));
    }

    public String issueChannel(long channelId, String channelName) {
        return issue(AUD_CHANNEL, String.valueOf(channelId), Map.of("channelName", channelName));
    }

    public String issueAdmin(long adminId, String account, String name, String roleCode, int tokenVersion) {
        return issue(AUD_ADMIN, String.valueOf(adminId), Map.of(
                "account", account,
                "name", name,
                "role", roleCode,
                "tv", tokenVersion));
    }

    /** 解析并校验 audience、签名、有效期；任一不符抛 2001。 */
    public Claims parse(String audience, String token) {
        Jws<Claims> jws;
        try {
            jws = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        Claims claims = jws.getPayload();
        // jjwt 0.12 的 getAudience() 返回 Set<String>
        if (claims.getAudience() == null || !claims.getAudience().contains(audience)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return claims;
    }

    private String issue(String audience, String subject, Map<String, Object> claims) {
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(properties.getJwt().ttlHours(audience) * 3600);
        return Jwts.builder()
                .subject(subject)
                .audience().add(audience).and()
                .claims(claims)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(key)
                .compact();
    }
}
