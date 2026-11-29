package cn.yqcard.channel.order.vo;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 进度与对账（接口 #45）。数据实时统计自 t_card / t_redeem_code，不依赖 activated_count 冗余列。
 *
 * @param activationRate 激活率（%），保留 1 位小数
 */
public record ChannelOrderProgressVo(
        int cardQty,
        long activatedCount,
        long voidCount,
        long unactivatedCount,
        long verifyCount,
        BigDecimal activationRate,
        LocalDate redeemExpireDate,
        CodesSummaryVo codesSummary) {
}
