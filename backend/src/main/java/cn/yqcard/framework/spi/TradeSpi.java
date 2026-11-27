package cn.yqcard.framework.spi;

/** 交易域能力（trade 模块实现）。被 card 模块的定时任务调用。 */
public interface TradeSpi {
    /**
     * 个人自购卡超 90 天未实名：对该卡的来源订单发起系统自动全额退款（refund_type=1），
     * 并通过 CardSpi.markRefunded 把卡置为已退款。
     */
    void autoRefundUnrealname(long cardId, long orderId);

    /** 学生证驳回后 7 天未选择：自动全额退款（refund_type=2），卡置为已退款。 */
    void autoRefundStudentRejected(long cardId, long orderId);

    /** 订单关闭（30 分钟未支付）或全额退款后回补价格规则的已售数量。 */
    void releaseStock(long priceRuleId, int qty);
}
