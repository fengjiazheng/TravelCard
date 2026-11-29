package cn.yqcard.trade.job;

import cn.yqcard.mall.order.OrderService;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.trade.event.TradePaidEventProcessor;
import cn.yqcard.trade.order.OrderExtEntity;
import cn.yqcard.trade.order.OrderExtMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import cn.yqcard.framework.spi.TradeSpi;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * trade 的两个 5 分钟任务（文档 5.11）：
 * <ul>
 *   <li>已支付未开卡补开：订单已支付、支付早于宽限期、且没有 paid_event_done 标记 → 调同一个开卡服务；连续失败 3 次告警并放弃；</li>
 *   <li>超时未支付关单：订单 30 分钟未支付自动关闭并回补库存（30 分钟是常量，全局参数里没有对应键）。</li>
 * </ul>
 * 幂等可重跑、按 500 条分批、单次 ≤ 5 分钟。
 */
@Service
public class TradeOrderJobService {
    /** 宽限期：只处理支付时间早于 2 分钟前的订单，避免和刚回调的订单抢（测试 JVM 里任务也会触发）。 */
    static final int REOPEN_GRACE_MINUTES = 2;
    /** 订单超时关单时间（分钟）。全局参数里没有对应键，按文档 U3 的「30 分钟」取常量。 */
    static final int ORDER_TIMEOUT_MINUTES = 30;
    static final int MAX_ATTEMPTS = 3;
    private static final int BATCH = 500;
    private static final Logger log = LoggerFactory.getLogger(TradeOrderJobService.class);

    private final OrderService orderService;
    private final OrderExtMapper extMapper;
    private final TradeSpi tradeSpi;
    private final TradePaidEventProcessor processor;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Map<String, Integer> failures = new ConcurrentHashMap<>();
    private final Set<String> abandoned = ConcurrentHashMap.newKeySet();

    public TradeOrderJobService(OrderService orderService, OrderExtMapper extMapper, TradeSpi tradeSpi,
                                TradePaidEventProcessor processor, AuditLogService auditLog, NotifyService notifyService,
                                JdbcTemplate jdbc, PlatformTransactionManager txManager) {
        this.orderService = orderService;
        this.extMapper = extMapper;
        this.tradeSpi = tradeSpi;
        this.processor = processor;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
    }

    /** 每 5 分钟：已支付未开卡补开。返回本次处理（真正开卡 / 续期 / 激活）的订单数。 */
    public int reopenPaidUnopened() {
        int processed = 0;
        int failed = 0;
        try {
            LocalDateTime before = cn.yqcard.common.Yq.now().minusMinutes(REOPEN_GRACE_MINUTES);
            List<String> candidates = jdbc.queryForList("SELECT o.order_no FROM t_order o JOIN t_order_ext x ON x.order_id = o.id "
                            + "WHERE o.status = 1 AND o.pay_time < ? AND NOT EXISTS (SELECT 1 FROM t_audit_log a "
                            + "WHERE a.action = ? AND a.target_type = 'order' AND a.target_id = CAST(o.id AS CHAR) "
                            + "COLLATE utf8mb4_general_ci) "
                            + "ORDER BY o.id LIMIT " + BATCH,
                    String.class, before, TradePaidEventProcessor.MARKER_ACTION);
            log.info("补开任务开始，候选 {} 条", candidates.size());
            for (String orderNo : candidates) {
                if (abandoned.contains(orderNo)) {
                    continue;
                }
                try {
                    if (processor.process(orderNo).processed()) {
                        processed++;
                    }
                    failures.remove(orderNo);
                } catch (RuntimeException e) {
                    failed++;
                    int n = failures.merge(orderNo, 1, Integer::sum);
                    if (n >= MAX_ATTEMPTS) {
                        abandoned.add(orderNo);
                        notifyService.alert("reopen_failed", "orderNo=" + orderNo + " attempts=" + n
                                + " reason=" + e.getClass().getSimpleName());
                    }
                }
            }
        } catch (RuntimeException e) {
            notifyService.alert("job_failed", "已支付未开卡补开: " + e.getClass().getSimpleName() + " " + e.getMessage());
            throw e;
        }
        log.info("补开任务结束，处理 {} 条，失败 {} 条", processed, failed);
        return processed;
    }

    /** 每 5 分钟：30 分钟未支付的卡业务订单关单并回补库存。返回关闭条数。 */
    public int closeTimeoutOrders() {
        int closed = 0;
        try {
            LocalDateTime deadline = cn.yqcard.common.Yq.now().minusMinutes(ORDER_TIMEOUT_MINUTES);
            List<String> candidates = jdbc.queryForList("SELECT o.order_no FROM t_order o JOIN t_order_ext x ON x.order_id = o.id "
                    + "WHERE o.status = 0 AND o.create_time < ? ORDER BY o.id LIMIT " + BATCH, String.class, deadline);
            log.info("关单任务开始，候选 {} 条", candidates.size());
            for (String orderNo : candidates) {
                closed += tx.execute(status -> closeOne(orderNo));
            }
        } catch (RuntimeException e) {
            notifyService.alert("job_failed", "超时未支付关单: " + e.getClass().getSimpleName() + " " + e.getMessage());
            throw e;
        }
        log.info("关单任务结束，关闭 {} 条", closed);
        return closed;
    }

    private int closeOne(String orderNo) {
        var order = orderService.findByNo(orderNo).orElse(null);
        if (order == null || order.getStatus() == null || order.getStatus() != OrderService.STATUS_UNPAID) {
            return 0; // 期间已支付 / 已关闭
        }
        OrderExtEntity ext = extMapper.selectOne(new LambdaQueryWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getOrderId, order.getId()));
        orderService.markClosed(orderNo);
        if (ext != null && ext.getPriceRuleId() != null) {
            tradeSpi.releaseStock(ext.getPriceRuleId(), ext.getCardQty() == null ? 1 : ext.getCardQty());
        }
        auditLog.logSystem("order_closed_timeout", "order", order.getId(), "超时 " + ORDER_TIMEOUT_MINUTES + " 分钟未支付，自动关闭");
        return 1;
    }
}
