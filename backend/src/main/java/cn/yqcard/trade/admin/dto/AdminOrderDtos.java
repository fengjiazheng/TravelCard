package cn.yqcard.trade.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 后台订单接口入参（record）。 */
public final class AdminOrderDtos {
    private AdminOrderDtos() {
    }

    /** #58 线下收款登记。 */
    public record OfflinePayReq(LocalDateTime payTime, BigDecimal payAmount, String voucherUrl, String transactionNo,
                                String remark) {
    }
}
