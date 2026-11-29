package cn.yqcard.channel.order.vo;

/** 兑换码状态汇总（按 t_redeem_code.status 分组计数）。 */
public record CodesSummaryVo(long unused, long used, long invalid) {
}
