package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.NotBlank;

/** 工会端提交团购单（接口 #42）：待提交 → 待付款。 */
public record SubmitChannelOrderCmd(@NotBlank(message = "必填") String requestId) {
}
