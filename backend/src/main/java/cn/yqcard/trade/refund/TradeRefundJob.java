package cn.yqcard.trade.refund;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 退款重试（文档 5.8.2）：每 5 分钟把「待打款」且超过宽限期的退款用同一个 out_refund_no 再调一次。 */
@Component
public class TradeRefundJob {
    private static final Logger log = LoggerFactory.getLogger(TradeRefundJob.class);

    private final TradeRefundService service;
    private final cn.yqcard.platform.notify.NotifyService notifyService;

    public TradeRefundJob(TradeRefundService service, cn.yqcard.platform.notify.NotifyService notifyService) {
        this.service = service;
        this.notifyService = notifyService;
    }

    @Scheduled(cron = "0 */5 * * * ?")
    public void retryPendingRefunds() {
        try {
            service.retryPendingRefunds();
        } catch (RuntimeException e) {
            log.error("退款重试任务失败", e);
            notifyService.alert("job_failed", "退款重试: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }
}
