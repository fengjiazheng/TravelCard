package cn.yqcard.channel.redeem.dto;

import jakarta.validation.constraints.NotBlank;

/** 持卡人兑换（接口 #19）：code 为 12 位兑换码（长度以参数 redeem.length 为准）。 */
public record RedeemCmd(@NotBlank(message = "必填") String code, @NotBlank(message = "必填") String requestId) {
}
