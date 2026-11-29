package cn.yqcard.channel.redeem.vo;

/** 工会端兑换码列表项（接口 #47）：只有掩码，完整码只在导出文件里。 */
public record ChannelRedeemCodeVo(String codeMask, int status, String statusName, String usedDate,
                                  String invalidReason) {
}
