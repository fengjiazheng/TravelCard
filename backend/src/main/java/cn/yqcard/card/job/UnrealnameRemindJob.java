package cn.yqcard.card.job;

import cn.yqcard.common.Yq;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日 09:00 未实名提醒（第 30 / 80 天）。逻辑在 {@link UnrealnameRemindService}。 */
@Component
public class UnrealnameRemindJob {
    private final UnrealnameRemindService service;

    public UnrealnameRemindJob(UnrealnameRemindService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 0 9 * * ?")
    public void run() {
        service.run(Yq.today());
    }
}
