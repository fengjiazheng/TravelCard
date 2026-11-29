package cn.yqcard.channel.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 工会端团购单列表项（接口 #39）。 */
public record ChannelOrderItemVo(
        long id,
        String orderNo,
        LocalDateTime createTime,
        int cardQty,
        BigDecimal unitPrice,
        BigDecimal totalAmount,
        int status,
        String statusName,
        int deliverMode,
        String deliverModeName,
        int source,
        String sourceName,
        List<ChannelOrderActionVo> actions) {
}
