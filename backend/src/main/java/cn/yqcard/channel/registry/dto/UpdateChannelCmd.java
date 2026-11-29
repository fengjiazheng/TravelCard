package cn.yqcard.channel.registry.dto;

/**
 * 编辑工会单位（接口 #87）：传入的字段才会修改，null 表示不改；邀请码不可改。
 *
 * @param status 1 启用 0 停用
 */
public record UpdateChannelCmd(
        String channelName,
        String contactName,
        String contactMobile,
        Integer unitType,
        Integer status,
        String remark) {
}
