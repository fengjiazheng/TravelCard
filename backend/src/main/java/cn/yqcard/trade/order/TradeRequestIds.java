package cn.yqcard.trade.order;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内的 requestId → orderNo 去重表（文档 7.1：写接口带 requestId，重复请求返回首次结果）。
 * 条目 10 分钟过期、上限 1 万条；跨实例去重依赖订单表的唯一索引与业务状态，这里只挡同一实例的重复提交。
 */
public final class TradeRequestIds {
    private static final long TTL_MILLIS = 10 * 60 * 1000L;
    private static final int MAX_ENTRIES = 10_000;

    public record Hit(String orderNo, long createdAt) {
        boolean expired(long now) {
            return now - createdAt > TTL_MILLIS;
        }
    }

    private final Map<String, Hit> cache = new ConcurrentHashMap<>();

    public String get(String requestId) {
        if (requestId == null) {
            return null;
        }
        Hit hit = cache.get(requestId);
        if (hit == null) {
            return null;
        }
        if (hit.expired(System.currentTimeMillis())) {
            cache.remove(requestId, hit);
            return null;
        }
        return hit.orderNo();
    }

    public void put(String requestId, String orderNo) {
        if (requestId == null) {
            return;
        }
        if (cache.size() >= MAX_ENTRIES) {
            long now = System.currentTimeMillis();
            cache.entrySet().removeIf(e -> e.getValue().expired(now));
            if (cache.size() >= MAX_ENTRIES) {
                cache.clear();
            }
        }
        cache.put(requestId, new Hit(orderNo, System.currentTimeMillis()));
    }
}
