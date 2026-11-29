package cn.yqcard.verify;

import java.util.List;

/**
 * 核销域枚举常量（开发文档 1.5 状态与枚举总表）。对外文案统一用这里的名称，禁止散落魔法数字。
 *
 * <p>【基座文件】由 Manager（兰琪）提供并持有，Worker 一律只读；需要新增常量请写在自己的类里并在报告里说明。
 */
public final class VerifyTypes {
    private VerifyTypes() {
    }

    /** 核销方式 t_verify_record.verify_type。 */
    public static final int TYPE_SCAN = 1;
    public static final int TYPE_MANUAL = 2;
    public static final int TYPE_SUPPLEMENT = 3;

    /** 核销记录状态 t_verify_record.status。 */
    public static final int RECORD_ACTIVE = 1;
    public static final int RECORD_CANCELLED = 2;

    /** 逐笔复核 t_verify_record.settle_exclude。 */
    public static final int EXCLUDE_NO = 0;
    public static final int EXCLUDE_YES = 1;

    /** 记录结算状态 t_verify_record.settle_status。 */
    public static final int SETTLE_NO = 0;
    public static final int SETTLE_YES = 1;

    /** 核销端角色 t_verify_account.role：1 检票员，2 景区管理员。 */
    public static final int ROLE_TICKET = 1;
    public static final int ROLE_MANAGER = 2;

    /** 启停状态（t_verify_account.status / t_merchant.status / t_benefit.status）。 */
    public static final int ENABLED = 1;
    public static final int DISABLED = 0;

    /** 商户类型 merchant_type（本期只有景区）。 */
    public static final int MERCHANT_SCENIC = 1;

    /** 权益类型 benefit_type：1 免首道门票，2 折扣，3 免费体验。 */
    public static final int BENEFIT_FREE_TICKET = 1;
    public static final int BENEFIT_DISCOUNT = 2;
    public static final int BENEFIT_FREE_TRIAL = 3;

    /** 商户档位。 */
    public static final List<String> TIERS = List.of("A", "B", "C", "D");

    /** 撤销原因（文档 4.2 V5、5.6）：误扫 / 未入园 / 设备故障。 */
    public static final List<String> CANCEL_REASONS = List.of("误扫", "未入园", "设备故障");

    public static String verifyTypeName(int verifyType) {
        return switch (verifyType) {
            case TYPE_SCAN -> "扫码";
            case TYPE_MANUAL -> "手输卡号";
            case TYPE_SUPPLEMENT -> "后台补录";
            default -> "未知";
        };
    }

    public static String recordStatusName(int status) {
        return switch (status) {
            case RECORD_ACTIVE -> "有效";
            case RECORD_CANCELLED -> "已撤销";
            default -> "未知";
        };
    }

    public static String roleName(int role) {
        return switch (role) {
            case ROLE_TICKET -> "检票员";
            case ROLE_MANAGER -> "景区管理员";
            default -> "未知";
        };
    }

    public static String merchantTypeName(int merchantType) {
        return switch (merchantType) {
            case 1 -> "景区";
            case 2 -> "餐饮";
            case 3 -> "住宿";
            case 4 -> "娱乐";
            case 5 -> "购物";
            default -> "未知";
        };
    }

    public static String benefitTypeName(int benefitType) {
        return switch (benefitType) {
            case BENEFIT_FREE_TICKET -> "免首道门票";
            case BENEFIT_DISCOUNT -> "折扣";
            case BENEFIT_FREE_TRIAL -> "免费体验";
            default -> "未知";
        };
    }
}
