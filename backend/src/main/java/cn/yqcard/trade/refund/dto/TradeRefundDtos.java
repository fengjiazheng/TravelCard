package cn.yqcard.trade.refund.dto;

/** 退款接口入参（record）。 */
public final class TradeRefundDtos {
    private TradeRefundDtos() {
    }

    /** #8 申请退款：reason 5~200 字；requestId 必填。 */
    public record ApplyRefundReq(String reason, String requestId) {
    }

    /** #61 受理：remark 必填；refundAmount 可选（默认订单实付）。 */
    public record AcceptRefundReq(String remark, java.math.BigDecimal refundAmount) {
    }

    /** #62 财务审核（发起退款）：金额取 refundAmount。 */
    public record ApproveRefundReq() {
    }

    /** #63 驳回：reason 必填。 */
    public record RejectRefundReq(String reason) {
    }
}
