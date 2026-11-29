package cn.yqcard.trade.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** trade 的定时任务入口（文档 5.11）：每 5 分钟补开 + 关单。逻辑在 {@link TradeOrderJobService}。 */
@Component
public class TradeOrderJob {
    private final TradeOrderJobService service;

    public TradeOrderJob(TradeOrderJobService service) {
        this.service = service;
    }

    /** 每 5 分钟：已支付未开卡补开。 */
    @Scheduled(cron = "0 */5 * * * ?")
    public void reopenPaidUnopened() {
        service.reopenPaidUnopened();
    }

    /** 每 5 分钟：超时未支付关单并回补库存。 */
    @Scheduled(cron = "0 */5 * * * ?")
    public void closeTimeoutOrders() {
        service.closeTimeoutOrders();
    }
}
