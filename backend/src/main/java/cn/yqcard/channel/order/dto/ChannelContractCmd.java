package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 上传 / 替换盖章合同（接口 #43）：fileUrl 为经 #98 上传后拿到的 URL。 */
public record ChannelContractCmd(
        @NotBlank(message = "必填") @Size(max = 512, message = "不能超过 512 个字符") String fileUrl) {
}
