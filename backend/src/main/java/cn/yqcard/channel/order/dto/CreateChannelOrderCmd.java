package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 工会端下单（接口 #41）：保存为草稿（待提交）。
 *
 * @param cardQty     卡量（1~200,000）必填
 * @param deliverMode 发放模式 1 兑换码 2 名单开卡，必填
 * @param requestId   幂等键，必填
 * @param productId   卡产品 id，可选（本期只有一个上架产品，不传则取第一个上架产品）
 */
public record CreateChannelOrderCmd(
        @NotNull(message = "卡量必填")
        @Min(value = 1, message = "卡量需为 1~200,000 的整数")
        @Max(value = 200000, message = "卡量需为 1~200,000 的整数")
        Integer cardQty,
        @NotNull(message = "发放模式必填")
        @Min(value = 1, message = "发放模式只能是 1 兑换码 / 2 名单开卡")
        @Max(value = 2, message = "发放模式只能是 1 兑换码 / 2 名单开卡")
        Integer deliverMode,
        @NotBlank(message = "必填") String requestId,
        Long productId) {
}
