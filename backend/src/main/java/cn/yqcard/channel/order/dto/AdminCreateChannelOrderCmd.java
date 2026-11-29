package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 运营后台代下单（接口 #88）：首批线下签约订单从这里补录，保存为「待付款」。
 *
 * @param contractFileUrl 线下合同扫描件，可选
 * @param remark          备注（如线下合同号），可选，≤ 255
 */
public record AdminCreateChannelOrderCmd(
        @NotNull(message = "必填") Long channelId,
        @NotNull(message = "必填") Long productId,
        @NotNull(message = "卡量必填")
        @Min(value = 1, message = "卡量需为 1~200,000 的整数")
        @Max(value = 200000, message = "卡量需为 1~200,000 的整数")
        Integer cardQty,
        @NotNull(message = "发放模式必填")
        @Min(value = 1, message = "发放模式只能是 1 兑换码 / 2 名单开卡")
        @Max(value = 2, message = "发放模式只能是 1 兑换码 / 2 名单开卡")
        Integer deliverMode,
        @Size(max = 512, message = "不能超过 512 个字符") String contractFileUrl,
        @Size(max = 255, message = "不能超过 255 个字符") String remark,
        @NotBlank(message = "必填") String requestId) {
}
