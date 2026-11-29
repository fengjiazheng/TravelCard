package cn.yqcard.trade.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #58 线下收款登记 / #59 手工开卡（文档 B3 / 9.3 用例 31）：登记后开卡、金额校验、幂等、角色。 */
class AdminOrderActionApiTest extends TradeCardTestBase {

    @Test
    void offlinePayRegistersAndOpensCards() throws Exception {
        String ops = adminLogin("ops01");
        String user = "ao-offline-" + tag();
        String orderNo = buyOrder(user, 1, 1);
        LocalDateTime payTime = cn.yqcard.common.Yq.now().withNano(0);

        // 金额不符 → 1001；GH 单号 → 1001
        assertThat(msg(post("/api/v1/admin/orders/" + orderNo + "/offline-pay", Map.of(
                "payTime", payTime.toString(), "payAmount", "1.00"), ops))).isEqualTo("收款金额与订单金额不一致");
        assertThat(msg(post("/api/v1/admin/orders/GH20261127001/offline-pay", Map.of(
                "payTime", payTime.toString(), "payAmount", "98.00"), ops)))
                .isEqualTo("团购单收款请使用 /admin/channel-orders/{id}/pay-confirm");
        assertThat(msg(post("/api/v1/admin/orders/DD0000000000000/offline-pay", Map.of(
                "payTime", payTime.toString(), "payAmount", "98.00"), ops))).isEqualTo("订单不存在");

        // 成功登记要在已提交事务里做：OrderPaidEvent 在 afterCommit 才发布
        JsonNode d = inNewTransaction(() -> data(post("/api/v1/admin/orders/" + orderNo + "/offline-pay", Map.of(
                "payTime", payTime.toString(), "payAmount", "98.00", "voucherUrl", "/files/v.jpg",
                "transactionNo", "TX-" + tag(), "remark", "对公转账"), ops)));
        assertThat(d.get("ok").asBoolean()).isTrue();
        assertThat(d.get("orderStatus").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM t_order WHERE order_no = ?", Integer.class, orderNo)).isEqualTo(1);
        // 线下收款记 offline（后台据此显示「对公转账」，和替身的 mock 区分开）
        assertThat(jdbc.queryForObject("SELECT pay_channel FROM t_order WHERE order_no = ?", String.class, orderNo))
                .isEqualTo("offline");
        assertThat(jdbc.queryForObject("SELECT transaction_id FROM t_order WHERE order_no = ?", String.class, orderNo))
                .startsWith("TX-");
        assertThat(jdbc.queryForObject("SELECT pay_time FROM t_order WHERE order_no = ?",
                java.time.LocalDateTime.class, orderNo)).isEqualTo(payTime);
        // 审计 + 支付事件开卡
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'offline_pay' AND target_type = 'order' "
                + "AND target_id = ?", Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        assertThat(cardsOf(orderNo)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'paid_event_done' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        assertThat(notifyLogScene(orderNo)).isGreaterThanOrEqualTo(1);

        // 已支付订单再登记 → 1001
        assertThat(msg(post("/api/v1/admin/orders/" + orderNo + "/offline-pay", Map.of(
                "payTime", payTime.toString(), "payAmount", "98.00"), ops))).isEqualTo("订单不支持线下收款登记");
    }

    private int notifyLogScene(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE biz_id = ?", Integer.class, orderNo);
    }

    @Test
    void manualOpenIdempotent() throws Exception {
        String ops = adminLogin("ops01");
        long userId = inNewTransaction(() -> userId("ao-manual-" + tag()));
        // 已支付未开卡：newOrder + markPaid + 手工插 ext（不经下单接口）
        String orderNo = inNewTransaction(() -> {
            var order = newOrder(userId, 1, "98.00");
            orderService.markPaid(order.getOrderNo(), "mock-manual-" + tag(), cn.yqcard.common.Yq.now());
            jdbc.update("INSERT INTO t_order_ext (order_id, order_no, biz_type, product_id, price_rule_id, channel_type, "
                    + "card_qty, no_refund_confirmed, invoice_type) VALUES (?, ?, 1, 1, 1, 2, 2, 1, 1)",
                    order.getId(), order.getOrderNo());
            return order.getOrderNo();
        });
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);

        JsonNode first = data(post("/api/v1/admin/orders/" + orderNo + "/manual-open", null, ops));
        assertThat(first.get("cardsCreated").asInt()).isEqualTo(2);
        assertThat(cardsOf(orderNo)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isEqualTo(soldBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'manual_open' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);

        // 再调 → 0（幂等）
        assertThat(data(post("/api/v1/admin/orders/" + orderNo + "/manual-open", null, ops))
                .get("cardsCreated").asInt()).isZero();
        assertThat(cardsOf(orderNo)).hasSize(2);
        // 未支付订单 → 0
        String unpaidUser = "ao-manual2-" + tag();
        String unpaid = inNewTransaction(() -> data(post("/api/v1/orders", Map.of("productId", 1, "priceRuleId", 1,
                "qty", 1, "noRefundConfirmed", true, "requestId", "u-" + tag()), userToken(unpaidUser))).get("orderNo").asText());
        assertThat(data(post("/api/v1/admin/orders/" + unpaid + "/manual-open", null, ops))
                .get("cardsCreated").asInt()).isZero();
        assertThat(cardsOf(unpaid)).isEmpty();
        // 不存在 → 1001
        assertThat(msg(post("/api/v1/admin/orders/DD0000000000000/manual-open", null, ops))).isEqualTo("订单不存在");
    }

    @Test
    void rolesForActions() throws Exception {
        assertCode(post("/api/v1/admin/orders/DD0000000000000/manual-open", null, null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/admin/orders/DD0000000000000/offline-pay", Map.of(), null), ErrorCode.UNAUTHORIZED);
        // 不存在的订单 → 1001
        assertThat(msg(post("/api/v1/admin/orders/DD0000000000000/manual-open", null, adminLogin("admin"))))
                .isEqualTo("订单不存在");
        String user = "ao-role-" + tag();
        String orderNo = buyOrder(user, 1, 1);
        assertCode(post("/api/v1/admin/orders/" + orderNo + "/offline-pay", Map.of("payAmount", "1.00"), adminLogin("fin01")),
                ErrorCode.FORBIDDEN);
    }
}
