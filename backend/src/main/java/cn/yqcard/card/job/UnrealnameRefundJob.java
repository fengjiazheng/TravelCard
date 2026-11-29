package cn.yqcard.card.job;

import cn.yqcard.common.Yq;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日 02:00 个人卡未实名退款。逻辑在 {@link UnrealnameRefundService}。 */
@Component
public class UnrealnameRefundJob {
    private final UnrealnameRefundService service;

    public UnrealnameRefundJob(UnrealnameRefundService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 0 2 * * ?")
    public void run() {
        service.run(Yq.today());
    }
}
