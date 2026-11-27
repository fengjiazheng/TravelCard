package cn.yqcard.common;

/**
 * 业务异常：带错误码，全局处理器会把 message 原样放进响应的 msg。
 */
public class BizException extends RuntimeException {
    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        this(errorCode, null);
    }

    /**
     * @param detail 补充说明。PARAM 直接用 detail 作为提示；其他错误码追加在默认文案之后，
     *               例如「今日已在本景区核销过（09:12）」。
     */
    public BizException(ErrorCode errorCode, String detail) {
        super(messageOf(errorCode, detail));
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public int code() {
        return errorCode.code();
    }

    public static BizException of(ErrorCode errorCode, String detail) {
        return new BizException(errorCode, detail);
    }

    /** 参数校验失败的快捷写法：1001 + 具体原因。 */
    public static BizException param(String detail) {
        return new BizException(ErrorCode.PARAM, detail);
    }

    private static String messageOf(ErrorCode errorCode, String detail) {
        if (detail == null || detail.isBlank()) {
            return errorCode.message();
        }
        if (errorCode == ErrorCode.PARAM) {
            return detail;
        }
        return errorCode.message() + "（" + detail + "）";
    }
}
