package cn.yqcard.card;

/**
 * 卡域枚举常量（开发文档 1.5 状态与枚举总表）。对外文案统一用这里的名称，禁止散落魔法数字。
 */
public final class CardStatus {
    private CardStatus() {
    }

    /** 卡状态 t_card.status。 */
    public static final int PENDING_REALNAME = 0;
    public static final int ACTIVE = 1;
    public static final int EXPIRED = 2;
    public static final int FROZEN = 3;
    public static final int REFUNDED = 4;
    /** 审核中（学生卡）；其中 holder.verify_status=2 对外展示为「审核不通过」 */
    public static final int VERIFYING = 5;
    /** 已作废（兑换码卡超 90 天未实名 / 已补发新卡） */
    public static final int VOID = 6;

    /** 卡来源 t_card.source_type。 */
    public static final int SOURCE_SELF = 1;
    public static final int SOURCE_REDEEM = 2;
    public static final int SOURCE_BATCH = 3;

    /** 销售渠道 t_card.channel_type。 */
    public static final int CHANNEL_UNION = 1;
    public static final int CHANNEL_CITIZEN = 2;
    public static final int CHANNEL_STUDENT = 3;

    /** 持卡人类型 t_card_holder.holder_type。 */
    public static final int HOLDER_ADULT = 1;
    public static final int HOLDER_STUDENT = 2;
    public static final int HOLDER_CHILD = 3;

    /** 学生证核验 t_card_holder.verify_status（非学生卡恒为 1）。 */
    public static final int VERIFY_PENDING = 0;
    public static final int VERIFY_PASSED = 1;
    public static final int VERIFY_REJECTED = 2;

    /** 个人信息授权 t_card_holder.auth_status：1 已同意 0 已撤回。 */
    public static final int AUTH_AGREED = 1;
    public static final int AUTH_REVOKED = 0;

    /** 删除申请 t_card_holder.delete_status。 */
    public static final int DELETE_NONE = 0;
    public static final int DELETE_APPLYING = 1;
    public static final int DELETE_DONE = 2;

    /** 占用「一证 N 张」名额的卡状态：有效、已冻结、审核中。 */
    public static final java.util.List<Integer> QUOTA_STATUSES = java.util.List.of(ACTIVE, FROZEN, VERIFYING);

    public static String statusName(int status) {
        return switch (status) {
            case PENDING_REALNAME -> "待实名";
            case ACTIVE -> "有效";
            case EXPIRED -> "已过期";
            case FROZEN -> "已冻结";
            case REFUNDED -> "已退款";
            case VERIFYING -> "审核中";
            case VOID -> "已作废";
            default -> "未知";
        };
    }

    /** 带学生证核验结果的卡状态名：审核中且已驳回 → 「审核不通过」。 */
    public static String statusName(int status, Integer holderVerifyStatus) {
        if (status == VERIFYING && holderVerifyStatus != null && holderVerifyStatus == VERIFY_REJECTED) {
            return "审核不通过";
        }
        return statusName(status);
    }

    public static String channelName(int channelType) {
        return switch (channelType) {
            case CHANNEL_UNION -> "工会";
            case CHANNEL_CITIZEN -> "市民";
            case CHANNEL_STUDENT -> "学生";
            default -> "未知";
        };
    }
}
