package cn.yqcard.mall.pay;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.mall.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * [替身] 微信支付。
 *
 * <ul>
 *   <li>POST /api/v1/orders/{no}/pay（接口 #5，持卡人 token）：返回 mock 支付参数；</li>
 *   <li>POST /api/v1/pay/notify（接口 #99，公开）：mock 支付回调，标记订单已支付并发布
 *       {@link OrderPaidEvent}。请求体 {orderNo, transactionId, payTime?, requestId?}；</li>
 *   <li>POST /api/v1/dev/pay/{orderNo}（公开，dev 联调用）：等价于对订单发起一次成功回调。</li>
 * </ul>
 * 监听器异常不会影响回调返回（文档 3.2.1：处理失败不能影响支付回调返回），
 * 由 trade 模块的「已支付未开卡补开」定时任务兜底。
 */
@RestController
@RequestMapping("/api/v1")
public class PayController {
    private static final Logger log = LoggerFactory.getLogger(PayController.class);

    private final OrderService orderService;
    private final ApplicationEventPublisher publisher;

    public PayController(OrderService orderService, ApplicationEventPublisher publisher) {
        this.orderService = orderService;
        this.publisher = publisher;
    }

    @PostMapping("/orders/{no}/pay")
    public ApiResponse<Map<String, Object>> pay(@PathVariable("no") String orderNo) {
        orderService.requireByNo(orderNo);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("timeStamp", String.valueOf(System.currentTimeMillis() / 1000));
        params.put("nonceStr", UUID.randomUUID().toString().replace("-", ""));
        params.put("package", "prepay_id=mock_" + orderNo);
        params.put("signType", "RSA");
        params.put("paySign", "mock-sign");
        // 替身标记：小程序开发环境见到它就不再调 wx.requestPayment（假参数过不了微信校验），直接走 dev 支付
        params.put("mock", true);
        return ApiResponse.ok(params);
    }

    @PostMapping("/pay/notify")
    public ApiResponse<Void> notify(@RequestBody NotifyRequest req) {
        dispatch(req.orderNo(), req.transactionId(), req.payTime(), req.requestId());
        return ApiResponse.ok(null);
    }

    @PostMapping("/dev/pay/{no}")
    public ApiResponse<Void> devPay(@PathVariable("no") String orderNo) {
        dispatch(orderNo, "mock-" + UUID.randomUUID(), null, null);
        return ApiResponse.ok(null);
    }

    private void dispatch(String orderNo, String transactionId, LocalDateTime payTime, String requestId) {
        if (orderNo == null || orderNo.isBlank()) {
            throw BizException.param("orderNo 必填");
        }
        boolean first = orderService.markPaid(orderNo, transactionId == null ? "mock-" + UUID.randomUUID() : transactionId,
                payTime);
        if (!first) {
            // 重复回调：幂等，不再发布事件
            return;
        }
        var order = orderService.requireByNo(orderNo);
        OrderPaidEvent event = new OrderPaidEvent(orderNo, order.getTransactionId(), order.getPayTime(),
                order.getPayAmount(), requestId == null ? UUID.randomUUID().toString() : requestId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // 在调用方事务提交后再发布，监听器读到的是已提交的订单状态
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishSafely(event);
                }
            });
        } else {
            publishSafely(event);
        }
    }

    private void publishSafely(OrderPaidEvent event) {
        try {
            publisher.publishEvent(event);
        } catch (RuntimeException e) {
            log.error("OrderPaidEvent 处理失败，等待补偿任务 orderNo={} request={}", event.orderNo(), event.requestId(), e);
        }
    }

    public record NotifyRequest(String orderNo, String transactionId, LocalDateTime payTime, String requestId) {
    }
}
