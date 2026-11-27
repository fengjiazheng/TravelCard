package cn.yqcard.common;

import org.slf4j.MDC;

/**
 * 统一返回结构：{"code":0,"msg":"ok","data":{...},"traceId":"..."}，code=0 为成功。
 */
public record ApiResponse<T>(int code, String msg, T data, String traceId) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, currentTraceId());
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String msg) {
        return new ApiResponse<>(errorCode.code(), msg == null ? errorCode.message() : msg, null, currentTraceId());
    }

    public static <T> ApiResponse<T> fail(int code, String msg) {
        return new ApiResponse<>(code, msg, null, currentTraceId());
    }

    private static String currentTraceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? "" : traceId;
    }
}
