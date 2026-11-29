package cn.yqcard.trade.job;

import cn.yqcard.mall.order.OrderService;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 5 分钟任务（文档 5.11 第 1 条 / 5.1.3）：已支付未开卡补开（2 分钟宽限）、30 分钟未支付关单并回补库存。 */
class TradeJobsTest extends TradeCardTestBase {
    @Autowired
    TradeOrderJobService jobs;
    @Autowired
    TradeSpi tradeSpi;
    @Autowired
    OrderService orderService;

    /** 已提交事务里造一笔指定状态与时间的订单 + ext（price_rule_id 可指定，用于隔离库存计数）；返回订单号。 */
    private String committedOrder(long userId, int status, LocalDateTime createTime, LocalDateTime payTime,
                                  long priceRuleId) throws Exception {
        return inNewTransaction(() -> {
            var order = newOrder(userId, 1, "98.00");
            jdbc.update("UPDATE t_order SET status = ?, create_time = ?, pay_time = ? WHERE order_no = ?",
                    status, createTime, payTime, order.getOrderNo());
            jdbc.update("INSERT INTO t_order_ext (order_id, order_no, biz_type, product_id, price_rule_id, channel_type, "
                    + "card_qty, no_refund_confirmed, invoice_type) VALUES (?, ?, 1, 1, ?, 2, 1, 1, 1)",
                    order.getId(), order.getOrderNo(), priceRuleId);
            return order.getOrderNo();
        });
    }

    private String committedOrder(long userId, int status, LocalDateTime createTime, LocalDateTime payTime) throws Exception {
        return committedOrder(userId, status, createTime, payTime, 1L);
    }

    @Test
    void reopenProcessesOldPaidOrdersWithGracePeriod() throws Exception {
        String user = "tj-reopen-" + tag();
        long userId = inNewTransaction(() -> userId(user));
        // 3 分钟前支付的订单（超过 2 分钟宽限期）→ 补开
        String old = committedOrder(userId, 1, cn.yqcard.common.Yq.now().minusMinutes(5),
                cn.yqcard.common.Yq.now().minusMinutes(3));
        // 刚支付（1 分钟内）的订单 → 跳过
        String fresh = committedOrder(inNewTransaction(() -> userId(user + "-fresh")), 1,
                cn.yqcard.common.Yq.now().minusMinutes(2), cn.yqcard.common.Yq.now().minusMinutes(1));

        int processed = inNewTransaction(jobs::reopenPaidUnopened);
        assertThat(cardsOf(old)).hasSize(1);
        assertThat(cardsOf(fresh)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'paid_event_done' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(old)))).isEqualTo(1);
        // 再跑一遍：都已有标记 / 未到宽限期 → 不再处理（processed 计数可能含其他测试留下的订单，但 fresh 永远不会被开卡）
        inCommitted(jobs::reopenPaidUnopened);
        assertThat(cardsOf(fresh)).isEmpty();
        assertThat(processed).isGreaterThanOrEqualTo(1);
    }

    @Test
    void closeTimeoutOrdersReleasesStock() throws Exception {
        // 先把库里历次运行遗留的超时未支付单关掉（任务会处理所有超时单），之后的 sold_count 变化就只来自本测试
        inCommitted(jobs::closeTimeoutOrders);
        String user = "tj-close-" + tag();
        // 走真实下单接口（已提交事务）：市民规则 sold_count +1，关单后应回补到下单前
        String timeout = inNewTransaction(() -> data(post("/api/v1/orders", Map.of("productId", 1, "priceRuleId", 1,
                "qty", 1, "noRefundConfirmed", true, "requestId", "tj-" + tag()), userToken(user))).get("orderNo").asText());
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        assertThat(soldBefore).isPositive();
        // 把它拨到 31 分钟前；再造一笔 10 分钟前的（不动）
        inNewTransaction(() -> jdbc.update("UPDATE t_order SET create_time = ? WHERE order_no = ?",
                cn.yqcard.common.Yq.now().minusMinutes(31), timeout));
        String fresh = inNewTransaction(() -> data(post("/api/v1/orders", Map.of("productId", 1, "priceRuleId", 1,
                "qty", 1, "noRefundConfirmed", true, "requestId", "tj2-" + tag()), userToken(user + "-f")))
                .get("orderNo").asText());
        inNewTransaction(() -> jdbc.update("UPDATE t_order SET create_time = ? WHERE order_no = ?",
                cn.yqcard.common.Yq.now().minusMinutes(10), fresh));

        inCommitted(jobs::closeTimeoutOrders);
        assertThat(orderService.requireByNo(timeout).getStatus()).isEqualTo(OrderService.STATUS_CLOSED);
        assertThat(orderService.requireByNo(fresh).getStatus()).isEqualTo(OrderService.STATUS_UNPAID);
        assertThat(orderService.requireByNo(timeout).getCloseTime()).isNotNull();
        // 超时单的扣减被回补（+1 / -1 抵消），未超时单的扣减仍在 → 总量 = 下单前的 soldBefore
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(soldBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'order_closed_timeout' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(timeout)))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT summary FROM t_audit_log WHERE action = 'order_closed_timeout' AND target_id = ?",
                String.class, String.valueOf(orderIdOf(timeout)))).contains("30 分钟");
        // 可重跑：已关闭的不会再关、库存不会再回补
        inCommitted(jobs::closeTimeoutOrders);
        assertThat(orderService.requireByNo(fresh).getStatus()).isEqualTo(OrderService.STATUS_UNPAID);
        assertThat(orderService.requireByNo(timeout).getStatus()).isEqualTo(OrderService.STATUS_CLOSED);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(soldBefore);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'order_closed_timeout' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(timeout)))).isEqualTo(1);
    }

    @Test
    void jobsAreIdempotentAcrossRuns() throws Exception {
        String user = "tj-idem-" + tag();
        long userId = inNewTransaction(() -> userId(user));
        String orderNo = committedOrder(userId, 1, cn.yqcard.common.Yq.now().minusMinutes(10),
                cn.yqcard.common.Yq.now().minusMinutes(9));
        inCommitted(jobs::reopenPaidUnopened);
        int cards = cardsOf(orderNo).size();
        int notified = jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE biz_id = ?", Integer.class, orderNo);
        inCommitted(jobs::reopenPaidUnopened);
        assertThat(cardsOf(orderNo)).hasSize(cards);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE biz_id = ?", Integer.class, orderNo))
                .isEqualTo(notified);
        assertThat(cards).isEqualTo(1);
    }
}
