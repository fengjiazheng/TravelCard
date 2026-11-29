package cn.yqcard.channel.registry.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增工会单位（接口 #86）。
 *
 * @param channelName   单位名称（必填，≤ 64）
 * @param contactName   经办人姓名（必填，≤ 32）
 * @param contactMobile 经办人手机号（必填，11 位，唯一）
 * @param unitType      单位类型，默认 1 工会
 * @param remark        备注（≤ 255）
 */
public record CreateChannelCmd(
        @NotBlank(message = "必填") String channelName,
        @NotBlank(message = "必填") String contactName,
        @NotBlank(message = "必填") String contactMobile,
        Integer unitType,
        String remark) {
}
