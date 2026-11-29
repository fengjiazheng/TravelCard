package cn.yqcard.channel.order.vo;

import java.util.List;

/** 工会端团购单列表（接口 #39）：单位信息 + 分页列表。 */
public record ChannelOrderPageVo(ChannelInfoVo channel, List<ChannelOrderItemVo> list, long total, long pageNo,
                                 long pageSize) {
}
