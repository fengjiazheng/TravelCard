package cn.yqcard.trade.admin.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 后台订单接口出参（record）。卡号只给后 4 位，不含证件号 / 手机号 / 姓名明文。 */
public final class AdminOrderVos {
    private AdminOrderVos() {
    }

    /** #56 订单列表项。 */
    public record AdminOrderVo(String orderNo, LocalDateTime createTime, LocalDateTime payTime, Integer channelType,
                               String channelName, int bizType, String bizName, int cardQty, BigDecimal payAmount,
                               String payChannel, int orderStatus, String orderStatusName, Integer cardStatus,
                               String cardStatusName, Integer refundStatus, String refundStatusName, Long userId) {
    }

    /** #57 详情里的卡。 */
    public record AdminOrderCardVo(long cardId, String cardNoTail, int status, String statusName, LocalDate startDate,
                                   LocalDate expireDate, String holderMask) {
    }

    /** #57 详情里的操作日志（只读 t_audit_log）。 */
    public record OrderLogVo(LocalDateTime time, String operatorName, String action, String summary) {
    }

    /** #57 订单详情。 */
    public record AdminOrderDetailVo(String orderNo, long userId, LocalDateTime createTime, LocalDateTime payTime,
                                     String payChannel, String transactionId, LocalDateTime closeTime, int orderStatus,
                                     String orderStatusName, int bizType, String bizName, Long productId, String productName,
                                     Long priceRuleId, Integer channelType, String channelName, Integer cardQty,
                                     BigDecimal totalAmount, BigDecimal payAmount, Boolean noRefundConfirmed,
                                     Integer refundType, String refundTypeName, Integer refundStatus, String refundStatusName,
                                     BigDecimal refundAmount, String refundReason, LocalDateTime refundApplyTime,
                                     LocalDateTime refundFinishTime, Integer invoiceType, String invoiceTitle,
                                     String invoiceTaxNo, Integer cardStatus, String cardStatusName,
                                     List<AdminOrderCardVo> cards, List<OrderLogVo> logs) {
    }

    /** #58 返回。 */
    public record OfflinePayVo(boolean ok, int orderStatus) {
    }

    /** #59 返回。 */
    public record ManualOpenVo(int cardsCreated) {
    }
}
