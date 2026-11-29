package cn.yqcard.channel.registry.vo;

/** 后台工会单位列表项（接口 #85）。手机号只给脱敏形式。 */
public record ChannelItemVo(
        long id,
        String channelName,
        int unitType,
        String contactName,
        String contactMobileMask,
        String inviteCode,
        String entryUrl,
        int status,
        long orderCount) {
}
