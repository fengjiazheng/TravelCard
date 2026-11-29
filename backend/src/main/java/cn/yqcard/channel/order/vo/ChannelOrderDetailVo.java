package cn.yqcard.channel.order.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 团购单详情（接口 #40）：全部字段 + 状态文案 + 收款账户。 */
public record ChannelOrderDetailVo(
        long id,
        String orderNo,
        long channelId,
        String channelName,
        long productId,
        int cardQty,
        BigDecimal unitPrice,
        BigDecimal totalAmount,
        int deliverMode,
        String deliverModeName,
        int source,
        String sourceName,
        int status,
        String statusName,
        int payType,
        int payStatus,
        String payStatusName,
        LocalDateTime payTime,
        BigDecimal payAmount,
        String payVoucher,
        String contractFileUrl,
        String invoiceTitle,
        String invoiceTaxNo,
        int invoiceType,
        String invoiceTypeName,
        int invoiceStatus,
        LocalDate redeemExpireDate,
        int activatedCount,
        String remark,
        LocalDateTime createTime,
        LocalDateTime updateTime,
        PayAccountVo payAccount) {
}
