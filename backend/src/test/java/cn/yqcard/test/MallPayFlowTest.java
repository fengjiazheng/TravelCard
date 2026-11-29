package cn.yqcard.test;

import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.mall.pay.OrderPaidEvent;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [替身] 订单与 mock 支付链路：创建订单 → 取支付参数 → 支付回调 → 订单已支付 + 发布 OrderPaidEvent。
 *
 * <p>支付成功事件在「事务提交后」发布，所以测试里要把下单与回调都放进已提交的事务
 * （{@link #inNewTransaction}），否则测试事务回滚、事件永远不会触发。
 */
@org.springframework.context.annotation.Import(MallPayFlowTest.PaidEventRecorder.class)
class MallPayFlowTest extends IntegrationTestBase {

    /**
     * 记录支付成功事件，供断言。
     * 注意：测试类内部的 @Component 不会被扫描到（Spring Boot 测试默认排除测试类及其内部类），
     * 所以用 @Import 显式注册。
     */
    @Component
    static class PaidEventRecorder {
        final List<OrderPaidEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        public void on(OrderPaidEvent event) {
                events.add(event);
        }
    }

    @Autowired
    PaidEventRecorder recorder;

    @Test
    void payParamsThenCallbackMarksPaidAndPublishesOnce() throws Exception {
        String token = userToken("pay-user");
        long userId = userId("pay-user");
        OrderEntity order = inNewTransaction(() -> newOrder(userId, 1, "98.00"));

        JsonNode payParams = data(post("/api/v1/orders/" + order.getOrderNo() + "/pay", null, token));
        assertThat(payParams.get("package").asText()).isEqualTo("prepay_id=mock_" + order.getOrderNo());
        // 替身参数带 mock 标记：小程序开发环境据此跳过 wx.requestPayment
        assertThat(payParams.get("mock").asBoolean()).isTrue();

        JsonNode notify = inNewTransaction(() -> post("/api/v1/pay/notify",
                Map.of("orderNo", order.getOrderNo(), "transactionId", "mock-tx-1", "requestId", "req-1"), null));
        assertThat(notify.get("code").asInt()).isZero();
        // 重复回调幂等：不再发布第二次事件
        inNewTransaction(() -> post("/api/v1/pay/notify",
                Map.of("orderNo", order.getOrderNo(), "requestId", "req-2"), null));

        OrderEntity paid = orderService.requireByNo(order.getOrderNo());
        assertThat(paid.getStatus()).isEqualTo(OrderService.STATUS_PAID);
        assertThat(paid.getTransactionId()).isEqualTo("mock-tx-1");

        List<OrderPaidEvent> mine = recorder.events.stream()
                .filter(e -> e.orderNo().equals(order.getOrderNo())).toList();
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).requestId()).isEqualTo("req-1");
        assertThat(mine.get(0).payAmount().compareTo(new java.math.BigDecimal("98.00"))).isZero();
    }

    @Test
    void payEndpointRequiresUserToken() throws Exception {
        long userId = userId("pay-user-2");
        OrderEntity order = inNewTransaction(() -> newOrder(userId, 1, "49.00"));
        assertCode(post("/api/v1/orders/" + order.getOrderNo() + "/pay", null, null),
                cn.yqcard.common.ErrorCode.UNAUTHORIZED);
    }
}
