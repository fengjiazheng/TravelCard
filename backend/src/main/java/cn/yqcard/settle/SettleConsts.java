package cn.yqcard.settle;

/**
 * 结算模块常量（枚举值以常量定义，不散落魔法数字，见文档 6.5）。
 *
 * <p>状态取值见文档 1.5；审计动作名见 6.3.8；通知场景名见附录 D.1。
 */
public final class SettleConsts {

    private SettleConsts() {
    }

    /** t_settle_statement.status：0 草稿 */
    public static final int STATUS_DRAFT = 0;
    /** 1 待确认 */
    public static final int STATUS_PENDING = 1;
    /** 2 已确认 */
    public static final int STATUS_CONFIRMED = 2;
    /** 3 已付款 */
    public static final int STATUS_PAID = 3;
    /** 4 有异议 */
    public static final int STATUS_OBJECTION = 4;

    /** t_settle_item.item_type：1 核销明细 */
    public static final int ITEM_VERIFY = 1;
    /** 2 红字冲减 */
    public static final int ITEM_RED_REVERSE = 2;
    /** 3 封顶核减 */
    public static final int ITEM_CAP_DEDUCTION = 3;

    /** t_settle_statement.confirm_type：1 主动确认 */
    public static final int CONFIRM_ACTIVE = 1;
    /** 2 逾期默认确认 */
    public static final int CONFIRM_OVERDUE = 2;

    /** t_verify_record.verify_type：1 扫码 2 手输卡号 3 后台补录（核销端枚举，只读展示用） */
    public static final int VERIFY_TYPE_SCAN = 1;
    public static final int VERIFY_TYPE_MANUAL = 2;
    public static final int VERIFY_TYPE_SUPPLEMENT = 3;

    /** 审计动作（t_audit_log.action）与对象类型 */
    public static final String ACTION_GENERATE = "statement_generate";
    public static final String ACTION_CAP_CONFIRM = "cap_confirm";
    public static final String ACTION_REGENERATE = "regenerate";
    public static final String ACTION_CONFIRM = "confirm";
    public static final String ACTION_OBJECTION = "objection";
    public static final String ACTION_AUTO_CONFIRM = "auto_confirm";
    public static final String ACTION_PAY = "pay";
    public static final String TARGET_STATEMENT = "statement";

    /** 通知场景（t_notify_log.scene）与告警类型 */
    public static final String SCENE_PENDING = "settle_pending";
    public static final String SCENE_REISSUED = "settle_reissued";
    public static final String SCENE_REMIND = "settle_remind";
    public static final String ALERT_OBJECTION = "settle_objection";
    public static final String ALERT_GENERATE_FAILED = "settle_generate_failed";

    /** 明细备注 */
    public static final String REMARK_OVER_CAP = "单卡累计超封顶";
    public static final String REMARK_CROSS_MONTH = "跨月补录";
    public static final String REMARK_CARRIED = "跨月结转";
    public static final String REMARK_SUPPLEMENT = "后台补录";
    /** 结算单备注：复核轮次用尽后挂起 */
    public static final String REMARK_OFFLINE = "转线下协商";

    public static String statusName(Integer status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case STATUS_DRAFT -> "草稿";
            case STATUS_PENDING -> "待确认";
            case STATUS_CONFIRMED -> "已确认";
            case STATUS_PAID -> "已付款";
            case STATUS_OBJECTION -> "有异议";
            default -> "未知";
        };
    }

    public static String itemName(Integer itemType) {
        if (itemType == null) {
            return null;
        }
        return switch (itemType) {
            case ITEM_VERIFY -> "核销明细";
            case ITEM_RED_REVERSE -> "红字冲减";
            case ITEM_CAP_DEDUCTION -> "封顶核减";
            default -> "未知";
        };
    }

    public static String confirmTypeName(Integer confirmType) {
        if (confirmType == null) {
            return null;
        }
        return switch (confirmType) {
            case CONFIRM_ACTIVE -> "主动确认";
            case CONFIRM_OVERDUE -> "逾期默认确认";
            default -> "未知";
        };
    }

    public static String verifyTypeName(Integer verifyType) {
        if (verifyType == null) {
            return null;
        }
        return switch (verifyType) {
            case VERIFY_TYPE_SCAN -> "扫码";
            case VERIFY_TYPE_MANUAL -> "手输卡号";
            case VERIFY_TYPE_SUPPLEMENT -> "后台补录";
            default -> "未知";
        };
    }
}
