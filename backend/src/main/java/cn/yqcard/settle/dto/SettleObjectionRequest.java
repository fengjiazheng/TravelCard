package cn.yqcard.settle.dto;

import java.util.List;

/** 景区端 #36 提异议：{recordIds（至少 1 条）, reason（5~200 字）, requestId}。 */
public record SettleObjectionRequest(List<Long> recordIds, String reason, String requestId) {
}
