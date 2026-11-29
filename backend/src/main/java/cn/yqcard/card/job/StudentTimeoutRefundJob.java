package cn.yqcard.card.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日 02:20 学生证超期退款。逻辑在 {@link StudentTimeoutRefundService}。 */
@Component
public class StudentTimeoutRefundJob {
    private final StudentTimeoutRefundService service;

    public StudentTimeoutRefundJob(StudentTimeoutRefundService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 20 2 * * ?")
    public void run() {
        service.run();
    }
}
