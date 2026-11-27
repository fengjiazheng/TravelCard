package cn.yqcard.common;

/**
 * 错误码表（开发文档附录 A）。message 是可直接展示给用户的文案。
 */
public enum ErrorCode {
    OK(0, "ok"),
    PARAM(1001, "参数错误"),
    UNAUTHORIZED(2001, "未登录或登录已失效"),
    FORBIDDEN(2002, "无权限"),
    SMS_CODE_INVALID(2003, "验证码错误或已过期"),
    MUST_CHANGE_PWD(2004, "请先修改初始密码"),
    BAD_CREDENTIALS(2005, "账号或密码错误"),
    CARD_NOT_FOUND(3001, "卡号有误，请核对"),
    CARD_FROZEN(3002, "该卡已冻结，请联系客服"),
    CARD_EXPIRED(3003, "该卡已过有效期"),
    CARD_NOT_REALNAME(3004, "请先完成实名认证"),
    CODE_INVALID(3005, "码无效，请刷新后重试"),
    CODE_EXPIRED(3006, "码已过期，请让游客刷新后重试"),
    VERIFIED_TODAY(3007, "今日已在本景区核销过"),
    YEAR_LIMIT(3008, "该卡本年次数已用完"),
    NO_BENEFIT(3009, "该卡不含本景区权益"),
    HOLIDAY_EXCLUDED(3010, "该卡在法定节假日不可用"),
    STUDENT_PENDING(3011, "学生证审核中，请稍候"),
    CARD_VOID(3012, "该卡已失效"),
    CARD_REFUNDED(3013, "该卡已退款"),
    CARD_SUSPENDED(3014, "该卡已暂停使用，请联系客服"),
    REALNAME_LIMIT(4001, "同一证件最多 2 张卡"),
    ID_FORMAT(4002, "身份证或姓名格式有误"),
    STUDENT_REJECTED(4003, "学生证审核未通过"),
    REALNAME_OVERDUE(4004, "待实名已超期"),
    ORDER_PAID(5001, "订单已支付"),
    STOCK_OUT(5002, "该价格已售罄"),
    PAY_FAILED(5003, "支付或退款调用失败"),
    REFUND_NOT_ALLOWED(5004, "该订单不支持退款"),
    REFUND_PROCESSING(5005, "退款处理中，请勿重复申请"),
    REDEEM_INVALID(6001, "码有误，请核对"),
    REDEEM_USED(6002, "该码已被使用"),
    REDEEM_EXPIRED(6003, "该码已过期"),
    REDEEM_VOID(6004, "该码已失效，请联系工会经办人"),
    STATEMENT_CLOSED(7001, "结算单已确认或已过确认截止日"),
    STATE_NOT_ALLOWED(7002, "当前状态不允许该操作"),
    CAP_AMOUNT_INVALID(7003, "封顶核减金额无效"),
    SYSTEM(9001, "系统繁忙，请稍后重试");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }
}
