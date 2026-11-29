package cn.yqcard.channel.order.vo;

/** 单位卡片（列表顶部的单位信息）；经办人姓名脱敏。 */
public record ChannelInfoVo(long id, String channelName, String contactName) {
}
