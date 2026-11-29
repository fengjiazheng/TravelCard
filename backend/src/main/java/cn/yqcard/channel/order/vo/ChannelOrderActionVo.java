package cn.yqcard.channel.order.vo;

/** 列表项上的可用操作（文档 4.3 G0a）：key 给前端路由，label 给按钮文案。 */
public record ChannelOrderActionVo(String key, String label) {
}
