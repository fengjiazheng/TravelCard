package cn.yqcard.mall.pay;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付成功事件（开发文档 3.2.1）：由支付回调在「订单置为已支付」之后发布；
 * 卡业务监听器按 biz_type 分流：1 购卡开卡 / 2 续费续期 / 3 补差价激活。
 *
 * @param orderNo       订单号
 * @param transactionId 支付单号（mock 为 mock- 前缀）
 * @param payTime       支付时间
 * @param payAmount     实付金额
 * @param requestId     回调 / 请求幂等键
 */
public record OrderPaidEvent(String orderNo, String transactionId, LocalDateTime payTime,
                             BigDecimal payAmount, String requestId) {
}
