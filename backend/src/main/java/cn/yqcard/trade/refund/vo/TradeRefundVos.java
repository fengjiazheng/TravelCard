package cn.yqcard.trade.refund.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 退款接口出参（record）。不含证件号 / 手机号 / 姓名明文。 */
public final class TradeRefundVos {
    private TradeRefundVos() {
    }

    /** #8 申请结果。 */
    public record ApplyRefundVo(int refundType, String refundTypeName, int refundStatus, String refundStatusName) {
    }

    /** #61 / #62 / #63 结果。 */
    public record RefundStatusVo(int refundStatus, String refundStatusName) {
    }

    /** #60 后台退款列表项。 */
    public record AdminRefundVo(long id, String orderNo, int bizType, String bizName, int channelType,
                                String channelName, String holderMask, Integer refundType, String refundTypeName,
                                int refundStatus, String refundStatusName, BigDecimal refundAmount, BigDecimal payAmount,
                                LocalDateTime applyTime, String reason, LocalDateTime auditTime,
                                LocalDateTime finishTime) {
    }
}
