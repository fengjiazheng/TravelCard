package cn.yqcard.mall.pay;

import java.math.BigDecimal;

/**
 * [替身] 微信支付能力。本期只有 mock 实现（直接成功）；接真实通道时替换实现，调用方不变。
 */
public interface WechatPayClient {
    /**
     * 申请退款。以 outRefundNo 为幂等键：同一单号重复调用不会重复退款。
     *
     * @return 微信侧退款单号
     */
    String refund(String outRefundNo, String orderTransactionId, BigDecimal amount, String reason);

    /** mock 实现：退款一定成功。 */
    class Mock implements WechatPayClient {
        @Override
        public String refund(String outRefundNo, String orderTransactionId, BigDecimal amount, String reason) {
            return "mock-refund-" + outRefundNo;
        }
    }
}
