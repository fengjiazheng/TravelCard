package cn.yqcard.platform.dashboard;

import java.math.BigDecimal;
import java.util.List;

/**
 * 工作台（文档 4.4 B1 简版看板，接口 #50）。金额为 BigDecimal（序列化为两位小数字符串）。
 */
public record DashboardVo(String month, Kpi kpi, List<ChannelProgress> channelProgress, List<Todo> todos,
                          List<MerchantRank> merchantRank) {

    /**
     * 指标卡。
     *
     * @param verifyRate        核销率（有核销记录的卡 ÷ 累计售卡），百分数保留两位小数，如 12.50 表示 12.50%
     * @param pendingStatements 待出结算单（家）：本月有有效核销但还没有结算单的商户数
     */
    public record Kpi(long soldCards, long verifiedCards, BigDecimal verifyRate, long monthVerify,
                      long pendingStatements) {
    }

    /** 渠道进度：目标值取全局参数 target.cards.*，实际值按 t_card.channel_type 统计。 */
    public record ChannelProgress(int channelType, String channelName, long actual, long target, BigDecimal rate) {
    }

    /** 待办：类型、名称、数量、直达链接（带筛选条件）。 */
    public record Todo(String type, String title, long count, String link) {
    }

    /**
     * 景区核销排行：已出单的取结算单，未出单的按本月核销记录试算（封顶核减 = 建议核减额）。
     *
     * @param statementStatus 结算单状态；未出单为 null
     */
    public record MerchantRank(long merchantId, String merchantName, long verifyCount, BigDecimal unitPrice,
                               BigDecimal countAmount, BigDecimal adjustAmount, BigDecimal capDeduction,
                               BigDecimal payableAmount, Integer statementStatus) {
    }
}
