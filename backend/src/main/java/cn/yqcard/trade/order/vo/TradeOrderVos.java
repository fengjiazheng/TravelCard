package cn.yqcard.trade.order.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** trade.order 接口出参（record）。不含证件号 / 手机号 / 姓名明文。 */
public final class TradeOrderVos {
    private TradeOrderVos() {
    }

    /** #4 / #9 / #16 下单返回；previewExpireDate 仅续费下单返回。 */
    public record CreatedOrderVo(String orderNo, BigDecimal payAmount, LocalDate previewExpireDate) {
    }

    /** 可用操作：前端按数组渲染，不做判断。 */
    public record ActionVo(String key, String label) {
    }

    /** 订单下的卡（列表不带起止日，详情带）。 */
    public record OrderCardVo(long cardId, String cardNo, int status, String statusName, LocalDate startDate,
                              LocalDate expireDate) {
    }

    /** 退款信息。 */
    public record RefundVo(Integer type, String typeName, int status, String statusName, BigDecimal amount,
                           String reason, LocalDateTime applyTime, LocalDateTime finishTime) {
    }

    /** 发票信息。 */
    public record InvoiceVo(int type, String title, String taxNo) {
    }

    /** #6 我的订单列表项。 */
    public record OrderListVo(String orderNo, LocalDateTime createTime, LocalDateTime payTime, int bizType,
                              String bizName, String productName, int qty, BigDecimal payAmount, int orderStatus,
                              Integer cardStatus, String cardStatusName, String statusName, String deadline,
                              List<ActionVo> actions, List<OrderCardVo> cards) {
    }

    /** #7 订单详情。 */
    public record OrderDetailVo(String orderNo, LocalDateTime createTime, LocalDateTime payTime, int orderStatus,
                                String orderStatusName, int bizType, String bizName, String productName, int qty,
                                BigDecimal payAmount, Integer cardStatus, String cardStatusName, String statusName,
                                List<OrderCardVo> cards, RefundVo refund, InvoiceVo invoice, String deadline,
                                List<ActionVo> actions) {
    }
}
