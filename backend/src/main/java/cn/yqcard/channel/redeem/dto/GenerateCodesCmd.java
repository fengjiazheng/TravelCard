package cn.yqcard.channel.redeem.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 生成兑换码（接口 #90）。
 *
 * @param qty              生成数量，默认 = 卡量 − 已生成（所有状态都算）
 * @param redeemExpireDate 兑换截止日 yyyy-MM-dd，默认参数 redeem.expire_default（次年 03-31）
 * @param requestId        幂等键，必填
 */
public record GenerateCodesCmd(Integer qty, String redeemExpireDate, @NotBlank(message = "必填") String requestId) {
}
