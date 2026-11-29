package cn.yqcard.settle.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 后台 #81 确认封顶核减。
 *
 * @param capDeduction 封顶核减合计（≤ 0），必须等于各卡最终核减额之和的相反数
 * @param adjustments  对建议额的分卡调整：amount 为该卡最终核减额（≤ 0，绝对值不超过建议核减额），reason 必填；可空
 * @param requestId    幂等键
 */
public record SettleCapRequest(BigDecimal capDeduction, List<SettleCapAdjustment> adjustments, String requestId) {

    /** 分卡调整。 */
    public record SettleCapAdjustment(Long cardId, BigDecimal amount, String reason) {
    }
}
