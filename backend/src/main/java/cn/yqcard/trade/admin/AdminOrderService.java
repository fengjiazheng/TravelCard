package cn.yqcard.trade.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.mall.pay.OrderPaidEvent;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.admin.dto.AdminOrderDtos.OfflinePayReq;
import cn.yqcard.trade.admin.vo.AdminOrderVos.AdminOrderCardVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.AdminOrderDetailVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.AdminOrderVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.ManualOpenVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.OfflinePayVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.OrderLogVo;
import cn.yqcard.trade.event.TradePaidEventProcessor;
import cn.yqcard.trade.order.TradeOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 后台订单（B3）：#56 列表筛选、#57 详情（卡号掩码 + 操作日志）、#58 线下收款登记、#59 手工开卡。
 * t_order 只经 {@link OrderService} 写；查询用 JdbcTemplate。
 */
@Service
public class AdminOrderService {
    private static final Logger log = LoggerFactory.getLogger(AdminOrderService.class);
    private static final String PRIMARY_CARD_STATUS = "COALESCE((SELECT c.status FROM t_card c WHERE c.order_id = o.id "
            + "AND c.status <> 6 ORDER BY c.seq_no LIMIT 1), (SELECT c.status FROM t_card c WHERE c.id = x.card_id))";
    private static final String TABLES = " FROM t_order o LEFT JOIN t_order_ext x ON x.order_id = o.id";
    /** detail / offlinePay 按 id 取行：SELECT 以 JOIN 的 ON 结尾，追加条件必须带上 WHERE（否则会把过滤条件并进 ON）。 */
    private static final String WHERE_BY_ID = " WHERE o.id = :id";
    private static final String SELECT = "SELECT o.id, o.order_no, o.user_id, o.create_time, o.pay_time, o.close_time, o.status, "
            + "o.biz_type AS order_biz_type, o.total_amount, o.pay_amount, o.pay_channel, o.transaction_id, "
            + "x.id AS ext_id, x.biz_type, x.product_id, x.price_rule_id, x.channel_type, x.card_qty, x.card_id, "
            + "x.no_refund_confirmed, x.refund_type, x.refund_status, x.refund_amount, x.refund_reason, "
            + "x.refund_apply_time, x.refund_finish_time, x.invoice_type, x.invoice_title, x.invoice_tax_no, "
            + PRIMARY_CARD_STATUS + " AS card_status" + TABLES;

    private final OrderService orderService;
    private final CardSpi cardSpi;
    private final ProductSpi productSpi;
    private final TradePaidEventProcessor paidEventProcessor;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final ApplicationEventPublisher publisher;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public AdminOrderService(OrderService orderService, CardSpi cardSpi, ProductSpi productSpi,
                             TradePaidEventProcessor paidEventProcessor, AuditLogService auditLog,
                             NotifyService notifyService, ApplicationEventPublisher publisher, JdbcTemplate jdbc,
                             NamedParameterJdbcTemplate namedJdbc) {
        this.orderService = orderService;
        this.cardSpi = cardSpi;
        this.productSpi = productSpi;
        this.paidEventProcessor = paidEventProcessor;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.publisher = publisher;
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    // ---------- #56 列表 ----------

    public PageResult<AdminOrderVo> page(String orderNo, String mobileTail, Integer channelType, Integer cardStatus,
                                         String payType, LocalDateTime startTime, LocalDateTime endTime,
                                         Boolean unopened, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (notBlank(orderNo)) {
            where.append(" AND o.order_no LIKE :orderNo");
            params.addValue("orderNo", "%" + orderNo.trim() + "%");
        }
        if (notBlank(mobileTail)) {
            where.append(" AND EXISTS (SELECT 1 FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                    + "WHERE h.mobile_tail = :mobileTail AND (c.order_id = o.id OR c.id = x.card_id))");
            params.addValue("mobileTail", mobileTail.trim());
        }
        if (channelType != null) {
            where.append(" AND x.channel_type = :channelType");
            params.addValue("channelType", channelType);
        }
        if (cardStatus != null) {
            where.append(" AND EXISTS (SELECT 1 FROM t_card c WHERE c.status = :cardStatus "
                    + "AND (c.order_id = o.id OR c.id = x.card_id))");
            params.addValue("cardStatus", cardStatus);
        }
        if (notBlank(payType)) {
            where.append(" AND o.pay_channel = :payType");
            params.addValue("payType", payType.trim());
        }
        if (startTime != null) {
            where.append(" AND o.create_time >= :startTime");
            params.addValue("startTime", startTime);
        }
        if (endTime != null) {
            where.append(" AND o.create_time <= :endTime");
            params.addValue("endTime", endTime);
        }
        if (Boolean.TRUE.equals(unopened)) {
            // 已支付未开卡（和工作台待办同一口径）：已支付的购卡订单，一张卡都还没开出
            where.append(" AND o.status = ").append(OrderService.STATUS_PAID)
                    .append(" AND o.biz_type = ").append(TradeTypes.BIZ_BUY)
                    .append(" AND NOT EXISTS (SELECT 1 FROM t_card c WHERE c.order_id = o.id)");
        }
        Long total = namedJdbc.queryForObject("SELECT COUNT(*)" + TABLES + where, params, Long.class);
        if (total == null || total == 0) {
            return PageResult.empty(query.pageNo(), query.pageSize());
        }
        List<Row> rows = namedJdbc.query(SELECT + where + " ORDER BY o.create_time DESC, o.id DESC LIMIT :limit OFFSET :offset",
                params.addValue("limit", query.pageSize()).addValue("offset", query.offset()), this::mapRow);
        List<AdminOrderVo> list = rows.stream().map(r -> new AdminOrderVo(r.orderNo, r.createTime, r.payTime,
                r.channelType == null ? null : r.channelType, TradeTypes.channelName(nz(r.channelType)), r.bizType,
                TradeTypes.bizName(r.bizType), r.cardQty, r.payAmount, r.payChannel, r.status,
                TradeOrderService.orderStatusName(r.status), r.cardStatus, cardStatusName(r.cardStatus, r),
                r.refundStatus, TradeTypes.refundStatusName(nz(r.refundStatus)), r.userId)).toList();
        return new PageResult<>(list, total, query.pageNo(), query.pageSize());
    }

    // ---------- #57 详情 ----------

    public AdminOrderDetailVo detail(String orderNo) {
        OrderEntity order = orderService.findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
        Row r = namedJdbc.query(SELECT + WHERE_BY_ID, new MapSqlParameterSource("id", order.getId()), this::mapRow)
                .stream().findFirst().orElseThrow(() -> BizException.param("订单不存在"));
        List<CardBrief> cards = cardsOf(r);
        CardBrief primary = cards.stream().filter(c -> c.status() != CardStatus.VOID).findFirst().orElse(cards.isEmpty() ? null : cards.get(0));
        List<AdminOrderCardVo> cardVos = cards.stream().map(c -> new AdminOrderCardVo(c.id(), Yq.Masks.tail(c.cardNo(), 4),
                c.status(), CardStatus.statusName(c.status(), c.holderVerifyStatus()), c.startDate(), c.expireDate(),
                c.holderMask())).toList();
        List<OrderLogVo> logs = jdbc.query("SELECT create_time, operator_name, action, summary FROM t_audit_log "
                        + "WHERE target_type = 'order' AND target_id IN (?, ?) ORDER BY id",
                (rs, n) -> new OrderLogVo(time(rs, "create_time"), rs.getString("operator_name"), rs.getString("action"),
                        rs.getString("summary")), String.valueOf(r.id), r.orderNo);
        return new AdminOrderDetailVo(r.orderNo, r.userId, r.createTime, r.payTime, r.payChannel, r.transactionId,
                r.closeTime, r.status, TradeOrderService.orderStatusName(r.status), r.bizType, TradeTypes.bizName(r.bizType),
                r.productId, r.productId == null ? null
                        : productSpi.getProduct(r.productId).map(p -> p.productName()).orElse(null),
                r.priceRuleId, r.channelType, TradeTypes.channelName(nz(r.channelType)), r.cardQty, r.totalAmount,
                r.payAmount, r.noRefundConfirmed == null ? null : r.noRefundConfirmed == 1, r.refundType,
                TradeOrderService.refundTypeName(r.refundType), r.refundStatus, TradeTypes.refundStatusName(nz(r.refundStatus)),
                r.refundAmount, r.refundReason, r.refundApplyTime, r.refundFinishTime, r.invoiceType, r.invoiceTitle,
                r.invoiceTaxNo, primary == null ? null : primary.status(),
                primary == null ? null : CardStatus.statusName(primary.status(), primary.holderVerifyStatus()),
                cardVos, logs);
    }

    // ---------- #58 线下收款登记 ----------

    /** 登记收款 → 订单已支付 → 事务提交后发布 OrderPaidEvent（照 PayController.dispatch）。 */
    @Transactional
    public OfflinePayVo offlinePay(String orderNo, OfflinePayReq req) {
        if (orderNo.startsWith("GH")) {
            throw BizException.param("团购单收款请使用 /admin/channel-orders/{id}/pay-confirm");
        }
        if (req.payTime() == null) {
            throw BizException.param("payTime 必填");
        }
        if (req.payAmount() == null) {
            throw BizException.param("payAmount 必填");
        }
        OrderEntity order = orderService.findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
        boolean cardOrder = jdbc.queryForObject("SELECT COUNT(*) FROM t_order_ext WHERE order_id = ?", Integer.class,
                order.getId()) > 0;
        if (!cardOrder || order.getStatus() == null || order.getStatus() != OrderService.STATUS_UNPAID) {
            throw BizException.param("订单不支持线下收款登记");
        }
        if (req.payAmount().compareTo(order.getPayAmount()) != 0) {
            throw BizException.param("收款金额与订单金额不一致");
        }
        String transactionNo = notBlank(req.transactionNo()) ? req.transactionNo().trim() : "OFFLINE-" + orderNo;
        // 线下收款要和微信支付区分开（后台列表按 pay_channel 显示支付方式、按它筛选）
        orderService.markPaid(orderNo, transactionNo, req.payTime(), OrderService.PAY_CHANNEL_OFFLINE);
        OrderEntity paid = orderService.requireByNo(orderNo);
        auditLog.log("offline_pay", "order", order.getId(), null,
                Map.of("payTime", String.valueOf(req.payTime()), "payAmount", req.payAmount(),
                        "voucherUrl", String.valueOf(req.voucherUrl()), "transactionNo", paid.getTransactionId(),
                        "remark", String.valueOf(req.remark())), "线下收款登记");
        OrderPaidEvent event = new OrderPaidEvent(orderNo, paid.getTransactionId(), paid.getPayTime(), paid.getPayAmount(),
                "offline-" + orderNo);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishSafely(event);
                }
            });
        } else {
            publishSafely(event);
        }
        return new OfflinePayVo(true, paid.getStatus());
    }

    private void publishSafely(OrderPaidEvent event) {
        try {
            publisher.publishEvent(event);
        } catch (RuntimeException e) {
            log.error("线下收款的支付事件处理失败，等待补开 orderNo={}", event.orderNo(), e);
        }
    }

    // ---------- #59 手工开卡 ----------

    /** 已支付未开卡（卡数 < 卡量）的购卡订单 → 走同一个开卡服务（幂等）；返回本次实际新开卡数。 */
    public ManualOpenVo manualOpen(String orderNo) {
        OrderEntity order = orderService.findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
        Integer bizType = jdbc.queryForObject("SELECT biz_type FROM t_order_ext WHERE order_id = ?", Integer.class, order.getId());
        Integer qty = jdbc.queryForObject("SELECT card_qty FROM t_order_ext WHERE order_id = ?", Integer.class, order.getId());
        int before = cardSpi.listByOrder(order.getId()).size();
        int created = 0;
        if (order.getStatus() != null && order.getStatus() == OrderService.STATUS_PAID
                && bizType != null && bizType == TradeTypes.BIZ_BUY && before < nz(qty)) {
            try {
                created = paidEventProcessor.process(orderNo).cardsCreated().size();
            } catch (RuntimeException e) {
                log.error("手工开卡失败 orderNo={}", orderNo, e);
                notifyService.alert("open_card_failed", "orderNo=" + orderNo + " manual_open reason=" + e.getClass().getSimpleName());
            }
        }
        auditLog.log("manual_open", "order", order.getId(), Map.of("cardsBefore", before),
                Map.of("cardsCreated", created), "手工开卡：" + created + " 张");
        return new ManualOpenVo(created);
    }

    // ---------- 内部 ----------

    private List<CardBrief> cardsOf(Row r) {
        List<CardBrief> cards = new ArrayList<>();
        if (r.bizType == TradeTypes.BIZ_BUY) {
            cards.addAll(cardSpi.listByOrder(r.id));
        } else if (r.cardId != null) {
            cardSpi.findById(r.cardId).ifPresent(cards::add);
        }
        return cards;
    }

    private String cardStatusName(Integer status, Row r) {
        if (status == null) {
            return null;
        }
        // 带学生证核验结果（审核中且驳回 → 审核不通过）
        CardBrief primary = cardsOf(r).stream().filter(c -> c.status() == status).findFirst().orElse(null);
        return primary == null ? CardStatus.statusName(status) : CardStatus.statusName(status, primary.holderVerifyStatus());
    }

    private Row mapRow(ResultSet rs, int n) throws SQLException {
        Row r = new Row();
        r.id = rs.getLong("id");
        r.orderNo = rs.getString("order_no");
        r.userId = rs.getObject("user_id") == null ? null : rs.getLong("user_id");
        r.createTime = time(rs, "create_time");
        r.payTime = time(rs, "pay_time");
        r.closeTime = time(rs, "close_time");
        r.status = rs.getInt("status");
        r.totalAmount = rs.getBigDecimal("total_amount");
        r.payAmount = rs.getBigDecimal("pay_amount");
        r.payChannel = rs.getString("pay_channel");
        r.transactionId = rs.getString("transaction_id");
        r.extId = rs.getObject("ext_id") == null ? null : rs.getLong("ext_id");
        r.bizType = rs.getInt("biz_type");
        r.productId = rs.getObject("product_id") == null ? null : rs.getLong("product_id");
        r.priceRuleId = rs.getObject("price_rule_id") == null ? null : rs.getLong("price_rule_id");
        r.channelType = rs.getObject("channel_type") == null ? null : rs.getInt("channel_type");
        r.cardQty = rs.getInt("card_qty");
        r.cardId = rs.getObject("card_id") == null ? null : rs.getLong("card_id");
        r.noRefundConfirmed = rs.getObject("no_refund_confirmed") == null ? null : rs.getInt("no_refund_confirmed");
        r.refundType = rs.getObject("refund_type") == null ? null : rs.getInt("refund_type");
        r.refundStatus = rs.getObject("refund_status") == null ? null : rs.getInt("refund_status");
        r.refundAmount = rs.getBigDecimal("refund_amount");
        r.refundReason = rs.getString("refund_reason");
        r.refundApplyTime = time(rs, "refund_apply_time");
        r.refundFinishTime = time(rs, "refund_finish_time");
        r.invoiceType = rs.getInt("invoice_type");
        r.invoiceTitle = rs.getString("invoice_title");
        r.invoiceTaxNo = rs.getString("invoice_tax_no");
        r.cardStatus = rs.getObject("card_status") == null ? null : rs.getInt("card_status");
        return r;
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toLocalDateTime();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    /** 查询结果行（订单 + 扩展 + 主卡状态）。 */
    private static final class Row {
        long id;
        String orderNo;
        Long userId;
        LocalDateTime createTime;
        LocalDateTime payTime;
        LocalDateTime closeTime;
        int status;
        BigDecimal totalAmount;
        BigDecimal payAmount;
        String payChannel;
        String transactionId;
        Long extId;
        int bizType;
        Long productId;
        Long priceRuleId;
        Integer channelType;
        int cardQty;
        Long cardId;
        Integer noRefundConfirmed;
        Integer refundType;
        Integer refundStatus;
        BigDecimal refundAmount;
        String refundReason;
        LocalDateTime refundApplyTime;
        LocalDateTime refundFinishTime;
        int invoiceType;
        String invoiceTitle;
        String invoiceTaxNo;
        Integer cardStatus;
    }
}
