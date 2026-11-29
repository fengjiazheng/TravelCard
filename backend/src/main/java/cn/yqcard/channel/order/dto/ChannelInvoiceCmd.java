package cn.yqcard.channel.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 开票信息（接口 #44）。
 *
 * @param invoiceTitle 发票抬头（默认单位名称），≤ 128
 * @param invoiceTaxNo 税号：15 / 18 / 20 位数字与大写字母
 * @param invoiceType  1 增值税专用发票 2 普通发票
 */
public record ChannelInvoiceCmd(
        @NotBlank(message = "必填") @Size(max = 128, message = "不能超过 128 个字符") String invoiceTitle,
        @NotBlank(message = "必填") String invoiceTaxNo,
        @NotNull(message = "票种必填")
        @Min(value = 1, message = "票种只能是 1 专票 / 2 普票")
        @Max(value = 2, message = "票种只能是 1 专票 / 2 普票")
        Integer invoiceType) {
}
