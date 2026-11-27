package cn.yqcard.framework.security;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * token 版本登记：改密 / 停用 / 重置密码后调用 {@link #bump}，使旧 token 立即失效（文档 4.2 V1a）。
 *
 * <p>进程内实现（单节点部署足够）；多节点部署时改为放数据库或缓存，接口不变。
 */
@Component
public class TokenRevocationRegistry {
    private final Map<String, AtomicInteger> versions = new ConcurrentHashMap<>();

    /** 把某账号的 token 版本 +1；之后所有携带更旧 tv 的 token 都会被拒绝。 */
    public int bump(String audience, long accountId) {
        return versions.computeIfAbsent(audience + ":" + accountId, k -> new AtomicInteger()).incrementAndGet();
    }

    /** 当前已失效的最高版本号（小于等于它的 token 版本都失效）。 */
    public int revokedThrough(String audience, long accountId) {
        AtomicInteger v = versions.get(audience + ":" + accountId);
        return v == null ? -1 : v.get() - 1;
    }

    public boolean isRevoked(String audience, long accountId, int tokenVersion) {
        return tokenVersion <= revokedThrough(audience, accountId);
    }
}
