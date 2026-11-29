package cn.yqcard.trade;

/**
 * 交易域枚举常量（开发文档 1.5 状态与枚举总表）。禁止在代码里散落魔法数字。
 */
public final class TradeTypes {
    private TradeTypes() {
    }

    /** 业务类型 t_order_ext.biz_type / t_order.biz_type。 */
    public static final int BIZ_BUY = 1;
    public static final int BIZ_RENEW = 2;
    public static final int BIZ_DIFF_PAY = 3;

    /** 退款类型 t_order_ext.refund_type。 */
    public static final int REFUND_NONE = 0;
    /** 系统自动·未实名超期（个人自购卡超 90 天未实名）。 */
    public static final int REFUND_SYSTEM_UNREALNAME = 1;
    /** 系统自动·学生证驳回后 7 天未选。 */
    public static final int REFUND_SYSTEM_STUDENT_TIMEOUT = 2;
    /** 用户选择·学生证驳回后选退款。 */
    public static final int REFUND_USER_STUDENT = 3;
    /** 客服受理的例外。 */
    public static final int REFUND_SERVICE = 4;

    /** 退款状态 t_order_ext.refund_status。 */
    public static final int REFUND_STATUS_NONE = 0;
    public static final int REFUND_STATUS_ACCEPTING = 1;
    public static final int REFUND_STATUS_WAIT_FINANCE = 2;
    public static final int REFUND_STATUS_WAIT_PAY = 3;
    public static final int REFUND_STATUS_DONE = 4;
    public static final int REFUND_STATUS_REJECTED = 5;

    /** 销售渠道（价格规则 / 订单扩展 / 卡）。 */
    public static final int CHANNEL_UNION = 1;
    public static final int CHANNEL_CITIZEN = 2;
    public static final int CHANNEL_STUDENT = 3;

    public static String channelName(int channelType) {
        return switch (channelType) {
            case CHANNEL_UNION -> "工会";
            case CHANNEL_CITIZEN -> "市民";
            case CHANNEL_STUDENT -> "学生";
            default -> "未知";
        };
    }

    public static String bizName(int bizType) {
        return switch (bizType) {
            case BIZ_BUY -> "购卡";
            case BIZ_RENEW -> "续费";
            case BIZ_DIFF_PAY -> "补差价";
            default -> "未知";
        };
    }

    public static String refundStatusName(int refundStatus) {
        return switch (refundStatus) {
            case REFUND_STATUS_NONE -> "无";
            case REFUND_STATUS_ACCEPTING -> "客服受理中";
            case REFUND_STATUS_WAIT_FINANCE -> "待财务审核";
            case REFUND_STATUS_WAIT_PAY -> "待打款";
            case REFUND_STATUS_DONE -> "已退款";
            case REFUND_STATUS_REJECTED -> "已驳回";
            default -> "未知";
        };
    }
}
