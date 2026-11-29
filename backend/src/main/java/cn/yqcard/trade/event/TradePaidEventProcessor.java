package cn.yqcard.trade.event;

import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.trade.TradeTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 支付成功事件的处理（文档 3.2.1 / 5.1.4）：监听器、补开定时任务、手工开卡（#59）都调用同一个 {@link #process}。
 *
 * <p>幂等：以订单号在进程内串行 + 行锁（t_order_ext FOR UPDATE，跨节点也只有一个通过）+ 处理后写
 * {@value #MARKER_ACTION} 审计；同一订单只处理一次，uk_order_seq 兜底。
 *
 * <p>{@link #process} 在独立事务（REQUIRES_NEW）里执行：监听器是在支付事务的 afterCommit 阶段被调用的，
 * 此时原事务资源仍绑定在线程上，REQUIRED 会「参与」一个已提交的事务而不再提交（Spring 文档要求
 * afterCommit 里的数据访问用 REQUIRES_NEW）。
 */
@Service
public class TradePaidEventProcessor {
    public static final String MARKER_ACTION = "paid_event_done";
    private static final Logger log = LoggerFactory.getLogger(TradePaidEventProcessor.class);

    /** 处理结果：processed = 本次真正处理了；cardsCreated = 本次新开的卡（仅购卡）。 */
    public record Outcome(boolean processed, List<Long> cardsCreated) {
        static final Outcome SKIPPED = new Outcome(false, List.of());
    }

    private final OrderService orderService;
    private final JdbcTemplate jdbc;
    private final CardSpi cardSpi;
    private final ProductSpi productSpi;
    private final TradeSpi tradeSpi;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final ParamService paramService;
    private final TransactionTemplate tx;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public TradePaidEventProcessor(OrderService orderService, JdbcTemplate jdbc, CardSpi cardSpi, ProductSpi productSpi,
                                   TradeSpi tradeSpi, AuditLogService auditLog, NotifyService notifyService,
                                   ParamService paramService, PlatformTransactionManager txManager) {
        this.orderService = orderService;
        this.jdbc = jdbc;
        this.cardSpi = cardSpi;
        this.productSpi = productSpi;
        this.tradeSpi = tradeSpi;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.paramService = paramService;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 处理一个已支付订单。非卡业务 / 未支付 / 已处理 → processed=false。
     * CardSpi 抛出的业务拒绝（例如续费时卡被冻结）视为终态：告警 + 写 paid_event_done，避免定时任务无限重试；
     * 其它异常向外抛（监听器告警后吞掉，定时任务补做）。
     */
    public Outcome process(String orderNo) {
        Object lock = locks.computeIfAbsent(orderNo, k -> new Object());
        try {
            synchronized (lock) {
                try {
                    return tx.execute(status -> doProcess(orderNo));
                } catch (BizException e) {
                    return reject(orderNo, e);
                }
            }
        } finally {
            locks.remove(orderNo, lock);
        }
    }

    private Outcome doProcess(String orderNo) {
        OrderEntity order = orderService.findByNo(orderNo).orElse(null);
        if (order == null) {
            return Outcome.SKIPPED;
        }
        // 行锁串行化同一订单的处理（跨节点也只有一个能通过）。按唯一索引 order_id 锁单行：
        // order_no 没有索引，用它 FOR UPDATE 会全表扫描并锁住所有行。
        List<Long> extIds = jdbc.queryForList("SELECT id FROM t_order_ext WHERE order_id = ? FOR UPDATE",
                Long.class, order.getId());
        if (extIds.isEmpty()) {
            return Outcome.SKIPPED; // 非卡业务订单
        }
        if (order.getStatus() == null || order.getStatus() != OrderService.STATUS_PAID || done(order.getId())) {
            return Outcome.SKIPPED;
        }
        OrderExtView ext = OrderExtView.load(jdbc, order.getId());
        LocalDate payDate = (order.getPayTime() == null ? Yq.now() : order.getPayTime()).toLocalDate();
        List<Long> created = List.of();
        if (ext.bizType == TradeTypes.BIZ_BUY) {
            created = cardSpi.createPendingCardsForOrder(order.getId(), ext.productId, ext.channelType, ext.cardQty);
            if (!created.isEmpty()) {
                notifyCardOpened(order, ext);
            }
        } else if (ext.bizType == TradeTypes.BIZ_RENEW) {
            cardSpi.renew(ext.cardId, payDate);
            notifyRenewed(order, ext);
        } else if (ext.bizType == TradeTypes.BIZ_DIFF_PAY) {
            cardSpi.activateAfterDiffPay(ext.cardId, payDate);
            releaseStudentQuota(ext);
            notifyCardActivated(order, ext);
        }
        auditLog.logSystem(MARKER_ACTION, "order", order.getId(), "biz=" + ext.bizType);
        return new Outcome(true, created);
    }

    private Outcome reject(String orderNo, BizException e) {
        OrderEntity order = orderService.findByNo(orderNo).orElse(null);
        log.error("支付成功事件业务拒绝 orderNo={} code={} msg={}", orderNo, e.code(), e.getMessage());
        notifyService.alert("open_card_failed", "orderNo=" + orderNo + " code=" + e.code() + " reason=" + e.getMessage());
        if (order != null && !done(order.getId())) {
            tx.executeWithoutResult(status -> auditLog.logSystem(MARKER_ACTION, "order", order.getId(),
                    "rejected code=" + e.code()));
        }
        return new Outcome(false, List.of());
    }

    private boolean done(long orderId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = ? AND target_type = 'order' "
                + "AND target_id = ?", Integer.class, MARKER_ACTION, String.valueOf(orderId));
        return n != null && n > 0;
    }

    /** 补差价：学生卡转为市民卡，回补学生名额（原订单的规则）。 */
    private void releaseStudentQuota(OrderExtView ext) {
        if (ext.sourceOrderId == null) {
            return;
        }
        Long ruleId = jdbc.queryForObject("SELECT price_rule_id FROM t_order_ext WHERE order_id = ?", Long.class,
                ext.sourceOrderId);
        if (ruleId != null) {
            tradeSpi.releaseStock(ruleId, 1);
        }
    }

    private void notifyCardOpened(OrderEntity order, OrderExtView ext) {
        String openid = openidOf(order.getUserId());
        if (openid == null) {
            return;
        }
        ProductBrief product = productSpi.getProduct(ext.productId).orElse(null);
        int days = product == null ? paramService.getInt("card.realname_limit_days") : product.realnameLimitDays();
        notifyService.subscribe("card_opened", openid, "开卡成功通知",
                NotifyService.params("productName", product == null ? "" : product.productName(),
                        "payTime", order.getPayTime() == null ? "" : order.getPayTime().toString().replace('T', ' '),
                        "realnameDeadline", Yq.today().plusDays(days).toString(),
                        "tips", "请在 " + days + " 天内完成实名，逾期自动全额退款"),
                "order", order.getOrderNo());
    }

    private void notifyRenewed(OrderEntity order, OrderExtView ext) {
        String openid = openidOf(order.getUserId());
        if (openid == null || ext.cardId == null) {
            return;
        }
        CardBrief card = cardSpi.findById(ext.cardId).orElse(null);
        notifyService.subscribe("renew_success", openid, "续费成功通知",
                NotifyService.params("cardNoTail", card == null ? "" : Yq.Masks.tail(card.cardNo(), 4),
                        "expireDate", card == null || card.expireDate() == null ? "" : card.expireDate().toString(),
                        "payAmount", order.getPayAmount() == null ? "" : order.getPayAmount().toPlainString()),
                "order", order.getOrderNo());
    }

    private void notifyCardActivated(OrderEntity order, OrderExtView ext) {
        String openid = openidOf(order.getUserId());
        if (openid == null || ext.cardId == null) {
            return;
        }
        CardBrief card = cardSpi.findById(ext.cardId).orElse(null);
        notifyService.subscribe("card_activated", openid, "年卡激活通知",
                NotifyService.params("cardNoTail", card == null ? "" : Yq.Masks.tail(card.cardNo(), 4),
                        "expireDate", card == null || card.expireDate() == null ? "" : card.expireDate().toString()),
                "order", order.getOrderNo());
    }

    private String openidOf(Long userId) {
        return userId == null ? null : jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
    }

    /** 订单扩展的只读视图。 */
    private record OrderExtView(long id, int bizType, long productId, int channelType, int cardQty, Long cardId,
                                Long sourceOrderId) {
        static OrderExtView load(JdbcTemplate jdbc, long orderId) {
            return jdbc.queryForObject("SELECT * FROM t_order_ext WHERE order_id = ?", (rs, n) -> new OrderExtView(
                    rs.getLong("id"), rs.getInt("biz_type"), rs.getLong("product_id"), rs.getInt("channel_type"),
                    rs.getInt("card_qty"), rs.getObject("card_id") == null ? null : rs.getLong("card_id"),
                    rs.getObject("source_order_id") == null ? null : rs.getLong("source_order_id")), orderId);
        }
    }

}
