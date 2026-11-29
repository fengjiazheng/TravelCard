package cn.yqcard.trade.order;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #9 补差价下单（文档 5.4.3 / 9.3 用例 8）：仅学生证已驳回的原购卡订单可补差价；金额 = 市民价 − 学生价；不扣库存；幂等。
 * 期望失败的调用放在测试事务里（已提交事务里抛业务异常会把它标成 rollback-only）。
 */
class DiffPayApiTest extends TradeCardTestBase {
    @Autowired
    OrderService orderService;

    private JsonNode diffPay(String orderNo, String user, String requestId) throws Exception {
        return inNewTransaction(() -> data(post("/api/v1/orders/" + orderNo + "/diff-pay",
                Map.of("requestId", requestId), userToken(user))));
    }

    @Test
    void diffPayCreatesOrderWithoutDeductingStock() throws Exception {
        String user = "dp-ok-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "学生",
                "idCardNo", newIdCard(), "mobile", "13909000002", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        // 审核中（未驳回）→ 1001
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/diff-pay", Map.of("requestId", "d0-" + tag()),
                userToken(user)))).isEqualTo("订单状态不支持补差价");
        // 驳回
        inNewTransaction(() -> jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", cardId));
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class);
        int citizenBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        String requestId = "dp-" + tag();

        JsonNode d = diffPay(orderNo, user, requestId);
        String diffOrder = d.get("orderNo").asText();
        assertThat(diffOrder).startsWith("DD").isNotEqualTo(orderNo);
        assertThat(d.get("payAmount").asText()).isEqualTo("49.00");
        Map<String, Object> ext = jdbc.queryForMap("SELECT * FROM t_order_ext WHERE order_no = ?", diffOrder);
        assertThat(ext.get("biz_type")).isEqualTo(3);
        assertThat(((Number) ext.get("card_id")).longValue()).isEqualTo(cardId);
        assertThat(((Number) ext.get("source_order_id")).longValue()).isEqualTo(orderIdOf(orderNo));
        assertThat(ext.get("channel_type")).isEqualTo(2);
        assertThat(ext.get("card_qty")).isEqualTo(1);
        assertThat(ext.get("price_rule_id")).isNull();
        assertThat(ext.get("no_refund_confirmed")).isEqualTo(1);
        assertThat(orderService.requireByNo(diffOrder).getStatus()).isEqualTo(OrderService.STATUS_UNPAID);
        assertThat(orderService.requireByNo(diffOrder).getBizType()).isEqualTo(3);
        // 不扣库存
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class)).isEqualTo(soldBefore);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isEqualTo(citizenBefore);

        // 重复调用（不同 requestId）→ 返回同一笔待支付补差价订单；同 requestId → 同一单
        assertThat(diffPay(orderNo, user, "dp2-" + tag()).get("orderNo").asText()).isEqualTo(diffOrder);
        assertThat(diffPay(orderNo, user, requestId).get("orderNo").asText()).isEqualTo(diffOrder);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_order o JOIN t_order_ext x ON x.order_id = o.id "
                + "WHERE o.user_id = (SELECT user_id FROM t_order WHERE order_no = ?) AND x.biz_type = 3",
                Integer.class, diffOrder)).isEqualTo(1);
    }

    @Test
    void diffPayRejectsOtherStates() throws Exception {
        // 非学生卡（有效）→ 1001
        String citizen = "dp-citizen-" + tag();
        String citizenOrder = buyAndPay(citizen, 1, 1);
        long citizenCard = cardsOf(citizenOrder).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + citizenCard + "/realname", Map.of("realName", "市民",
                "idCardNo", newIdCard(), "mobile", "13909000003", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(citizen))));
        assertThat(msg(post("/api/v1/orders/" + citizenOrder + "/diff-pay", Map.of("requestId", "d1-" + tag()),
                userToken(citizen)))).isEqualTo("订单状态不支持补差价");
        // 待实名卡 → 1001；未支付订单 → 1001
        String pendingUser = "dp-pending-" + tag();
        String pendingOrder = buyAndPay(pendingUser, 4, 1);
        assertThat(msg(post("/api/v1/orders/" + pendingOrder + "/diff-pay", Map.of("requestId", "d2-" + tag()),
                userToken(pendingUser)))).isEqualTo("订单状态不支持补差价");
        String unpaidUser = "dp-unpaid-" + tag();
        String unpaid = inNewTransaction(() -> data(post("/api/v1/orders", Map.of("productId", 1, "priceRuleId", 4,
                "qty", 1, "noRefundConfirmed", true, "requestId", "u-" + tag()), userToken(unpaidUser))).get("orderNo").asText());
        assertThat(msg(post("/api/v1/orders/" + unpaid + "/diff-pay", Map.of("requestId", "d3-" + tag()),
                userToken(unpaidUser)))).isEqualTo("订单状态不支持补差价");
        // 退款处理中 → 1001
        String user = "dp-refund-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "学生",
                "idCardNo", newIdCard(), "mobile", "13909000004", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        inNewTransaction(() -> jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", cardId));
        jdbc.update("UPDATE t_order_ext SET refund_status = 2 WHERE order_no = ?", orderNo);
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/diff-pay", Map.of("requestId", "d4-" + tag()), userToken(user))))
                .isEqualTo("退款处理中");
        // 归属 / 参数 / 登录态
        assertCode(post("/api/v1/orders/" + orderNo + "/diff-pay", Map.of("requestId", "d5-" + tag()),
                userToken("dp-other-" + tag())), ErrorCode.FORBIDDEN);
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/diff-pay", Map.of(), userToken(user)))).contains("requestId");
        assertThat(msg(post("/api/v1/orders/DD0000000000000/diff-pay", Map.of("requestId", "d6-" + tag()), userToken(user))))
                .isEqualTo("订单不存在");
        assertCode(post("/api/v1/orders/" + orderNo + "/diff-pay", Map.of("requestId", "d7-" + tag()), null),
                ErrorCode.UNAUTHORIZED);
    }
}
