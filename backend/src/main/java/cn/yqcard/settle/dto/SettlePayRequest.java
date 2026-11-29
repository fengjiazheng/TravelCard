package cn.yqcard.settle.dto;

import java.time.LocalDateTime;

/** 后台 #83 登记付款：{payTime, voucherUrl, requestId}。 */
public record SettlePayRequest(LocalDateTime payTime, String voucherUrl, String requestId) {
}
