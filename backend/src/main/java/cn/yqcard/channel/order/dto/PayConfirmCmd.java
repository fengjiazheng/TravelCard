package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 收款确认（接口 #89）。
 *
 * @param payTime    线下收款时间：yyyy-MM-dd HH:mm:ss、ISO 或 yyyy-MM-dd
 * @param payAmount  实收金额，必填且 > 0（如实登记，与订单金额不符由商务处理，系统不调卡量）
 * @param voucherUrl 回单 / 流水凭证 URL，可选
 */
public record PayConfirmCmd(
        @NotBlank(message = "必填") String payTime,
        @NotNull(message = "实收金额必填") BigDecimal payAmount,
        @Size(max = 512, message = "不能超过 512 个字符") String voucherUrl) {
}
