package cn.yqcard.channel.redeem;

import cn.yqcard.platform.notify.NotifyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时任务（文档 5.11）：每日 02:30 兑换码到期作废。逻辑在 {@link RedeemCodeService#voidExpiredCodes()}（可直接调用、幂等）。
 */
@Slf4j
@Component
public class RedeemCodeJobs {
    private final RedeemCodeService redeemCodeService;
    private final NotifyService notifyService;

    public RedeemCodeJobs(RedeemCodeService redeemCodeService, NotifyService notifyService) {
        this.redeemCodeService = redeemCodeService;
        this.notifyService = notifyService;
    }

    @Scheduled(cron = "0 30 2 * * ?")
    public void scheduled() {
        run();
    }

    /** 执行一次：失败告警，不让异常冒泡。 */
    public void run() {
        try {
            int voided = redeemCodeService.voidExpiredCodes();
            log.info("兑换码到期作废任务完成，处理 {} 个", voided);
        } catch (Exception e) {
            log.error("兑换码到期作废任务失败", e);
            notifyService.alert("job_failed", "兑换码到期作废任务失败：" + e.getMessage());
        }
    }
}
