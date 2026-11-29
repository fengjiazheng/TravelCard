package cn.yqcard.channel;

/**
 * 工会渠道模块全部枚举常量（文档 1.5 状态与枚举总表、6.3.6 建表注释）。
 *
 * <p>模块内禁止散落魔法数字，一律引用这里的常量；文案方法给接口的 statusName / 导出文件用。
 */
public final class ChannelStatus {

    private ChannelStatus() {
    }

    // ---------- t_channel ----------

    /** 渠道单位状态：1 启用。 */
    public static final int CHANNEL_ENABLED = 1;
    /** 渠道单位状态：0 停用。 */
    public static final int CHANNEL_DISABLED = 0;
    /** 单位类型：1 工会（本期只有工会）。 */
    public static final int UNIT_TYPE_UNION = 1;
    public static final int UNIT_TYPE_ENTERPRISE = 2;
    public static final int UNIT_TYPE_SCHOOL = 3;
    public static final int UNIT_TYPE_COMMUNITY = 4;

    /** 邀请码前缀，后接 3 位以上序号，如 YQGH001。 */
    public static final String INVITE_CODE_PREFIX = "YQGH";
    /** 工会 H5 入口路径（运营后台生成的入口链接 = scheme://host + /gh/{inviteCode}）。 */
    public static final String ENTRY_PATH = "/gh/";

    // ---------- t_channel_order ----------

    /** 团购单状态：0 待提交。 */
    public static final int ORDER_DRAFT = 0;
    /** 团购单状态：1 待付款。 */
    public static final int ORDER_PENDING_PAY = 1;
    /** 团购单状态：2 执行中（运营已确认收款）。 */
    public static final int ORDER_EXECUTING = 2;
    /** 团购单状态：3 已完成。 */
    public static final int ORDER_FINISHED = 3;
    /** 团购单状态：4 已取消。 */
    public static final int ORDER_CANCELLED = 4;

    /** 发放模式：1 兑换码。 */
    public static final int DELIVER_CODE = 1;
    /** 发放模式：2 名单开卡。 */
    public static final int DELIVER_ROSTER = 2;

    /** 来源：1 工会 H5 自助下单。 */
    public static final int SOURCE_H5 = 1;
    /** 来源：2 运营后台代下单。 */
    public static final int SOURCE_ADMIN = 2;

    /** 付款状态：0 待付款。 */
    public static final int PAY_UNPAID = 0;
    /** 付款状态：1 已确认。 */
    public static final int PAY_CONFIRMED = 1;
    /** 收款方式：1 对公转账（本期唯一）。 */
    public static final int PAY_TYPE_TRANSFER = 1;

    /** 发票类型：1 增值税专用发票。 */
    public static final int INVOICE_SPECIAL = 1;
    /** 发票类型：2 普通发票。 */
    public static final int INVOICE_NORMAL = 2;
    /** 开票状态：0 未开。 */
    public static final int INVOICE_NOT_ISSUED = 0;
    /** 开票状态：1 已开。 */
    public static final int INVOICE_ISSUED = 1;

    /** 工会渠道在价格规则里的 channel_type（1 工会 2 市民 3 学生）。 */
    public static final int PRICE_CHANNEL_TYPE_UNION = 1;
    /** 团购单卡量上限（文档 4.3 G1：整数 1~200,000）。 */
    public static final int MAX_CARD_QTY = 200_000;

    // ---------- t_redeem_code ----------

    /** 兑换码状态：0 未使用。 */
    public static final int CODE_UNUSED = 0;
    /** 兑换码状态：1 已使用。 */
    public static final int CODE_USED = 1;
    /** 兑换码状态：2 已作废。 */
    public static final int CODE_VOID = 2;

    /** 作废原因：超过兑换截止日仍未使用（定时任务 / 兑换时发现）。 */
    public static final String INVALID_REASON_EXPIRED = "超兑换截止";
    /** 作废原因：兑换后 90 天未实名（由 card 模块定时任务经 ChannelSpi 回调）。 */
    public static final String INVALID_REASON_UNREALNAME = "领取后 90 天未实名";

    // ---------- 只读统计用到的卡状态（t_card.status 归 card 模块，这里只用于查询条件与文案） ----------

    /** 卡状态：0 待实名。 */
    public static final int CARD_PENDING_REALNAME = 0;
    /** 卡状态：1 有效。 */
    public static final int CARD_ACTIVE = 1;
    /** 卡状态：2 已过期。 */
    public static final int CARD_EXPIRED = 2;
    /** 卡状态：3 已冻结。 */
    public static final int CARD_FROZEN = 3;
    /** 卡状态：4 已退款。 */
    public static final int CARD_REFUNDED = 4;
    /** 卡状态：5 审核中。 */
    public static final int CARD_REVIEWING = 5;
    /** 卡状态：6 已作废。 */
    public static final int CARD_VOID = 6;

    /** 团购单状态文案：0 待提交 1 待付款 2 执行中 3 已完成 4 已取消；未知返回空串。 */
    public static String orderStatusName(int status) {
        return switch (status) {
            case ORDER_DRAFT -> "待提交";
            case ORDER_PENDING_PAY -> "待付款";
            case ORDER_EXECUTING -> "执行中";
            case ORDER_FINISHED -> "已完成";
            case ORDER_CANCELLED -> "已取消";
            default -> "";
        };
    }

    /** 兑换码状态文案：0 未使用 1 已使用 2 已作废；未知返回空串。 */
    public static String codeStatusName(int status) {
        return switch (status) {
            case CODE_UNUSED -> "未使用";
            case CODE_USED -> "已使用";
            case CODE_VOID -> "已作废";
            default -> "";
        };
    }

    /** 发放模式文案：1 兑换码 2 名单开卡；未知返回空串。 */
    public static String deliverModeName(int mode) {
        return switch (mode) {
            case DELIVER_CODE -> "兑换码";
            case DELIVER_ROSTER -> "名单开卡";
            default -> "";
        };
    }

    /** 团购单来源文案：1 工会 H5 自助下单 2 运营后台代下单；未知返回空串。 */
    public static String sourceName(int source) {
        return switch (source) {
            case SOURCE_H5 -> "工会 H5 自助下单";
            case SOURCE_ADMIN -> "运营后台代下单";
            default -> "";
        };
    }

    /** 付款状态文案：0 待付款 1 已确认；未知返回空串。 */
    public static String payStatusName(int payStatus) {
        return switch (payStatus) {
            case PAY_UNPAID -> "待付款";
            case PAY_CONFIRMED -> "已确认";
            default -> "";
        };
    }

    /** 发票类型文案：1 增值税专用发票 2 普通发票；未知返回空串。 */
    public static String invoiceTypeName(int invoiceType) {
        return switch (invoiceType) {
            case INVOICE_SPECIAL -> "增值税专用发票";
            case INVOICE_NORMAL -> "普通发票";
            default -> "";
        };
    }

    /** 单位类型文案：1 工会 2 企业 3 学校 4 社区；未知返回空串。 */
    public static String unitTypeName(int unitType) {
        return switch (unitType) {
            case UNIT_TYPE_UNION -> "工会";
            case UNIT_TYPE_ENTERPRISE -> "企业";
            case UNIT_TYPE_SCHOOL -> "学校";
            case UNIT_TYPE_COMMUNITY -> "社区";
            default -> "";
        };
    }
}
