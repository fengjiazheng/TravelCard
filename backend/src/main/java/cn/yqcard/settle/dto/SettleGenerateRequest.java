package cn.yqcard.settle.dto;

/** 后台 #80 生成结算单：{month, requestId}。校验在 Service 里做（中文提示）。 */
public record SettleGenerateRequest(String month, String requestId) {
}
