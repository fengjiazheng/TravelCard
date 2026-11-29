package cn.yqcard.card.support;

/**
 * card 模块通知场景（文档 5.10 / 附录 D.1、D.2）与任务用常量。
 * 场景名会写进 t_notify_log.scene，任务去重按「场景 + biz_id」判断，不要随意改。
 */
public final class CardScenes {
    private CardScenes() {
    }

    public static final String EXPIRE_REMIND = "expire_remind";
    public static final String UNREALNAME_REMIND_30 = "unrealname_remind_30";
    public static final String UNREALNAME_REMIND_80 = "unrealname_remind_80";
    public static final String REDEEM_VOID_UNION = "redeem_void_union";
    public static final String JOB_FAILED = "job_failed";

    /** 第二次未实名提醒 = 提醒日 + 50 天（文档：第 30 天、第 80 天；参数 card.unrealname_remind_days 默认 30）。 */
    public static final int SECOND_REMIND_OFFSET_DAYS = 50;

    /** 任务日志 / 审计用：任务名。 */
    public static final String JOB_EXPIRE = "卡到期处理";
    public static final String JOB_UNREALNAME_REMIND = "未实名提醒";
    public static final String JOB_UNREALNAME_REFUND = "个人卡未实名退款";
    public static final String JOB_REDEEM_VOID = "兑换码卡作废";
    public static final String JOB_STUDENT_TIMEOUT_REFUND = "学生证超期退款";
}
