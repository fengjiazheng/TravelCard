package cn.yqcard.settle.dto;

/** 只带 requestId 的写操作（#82 红字冲减重出单）。 */
public record SettleActionRequest(String requestId) {
}
