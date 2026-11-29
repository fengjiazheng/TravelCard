package cn.yqcard.channel.order.vo;

import java.math.BigDecimal;

/** 团购单创建结果（#41 草稿 status=0 / #88 代下单 status=1）。 */
public record ChannelOrderCreatedVo(long id, String orderNo, BigDecimal unitPrice, BigDecimal totalAmount,
                                    int status) {
}
