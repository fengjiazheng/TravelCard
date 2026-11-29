package cn.yqcard.trade.order.dto;

/** trade.order 接口入参（record）。 */
public final class TradeOrderDtos {
    private TradeOrderDtos() {
    }

    /** #4 下单。 */
    public record CreateOrderReq(Long productId, Long priceRuleId, Integer qty, Integer invoiceType,
                                 String invoiceTitle, String invoiceTaxNo, Boolean noRefundConfirmed,
                                 String requestId) {
    }

    /** #9 补差价下单 / #16 续费下单：只要幂等键。 */
    public record RequestIdReq(String requestId) {
    }
}
