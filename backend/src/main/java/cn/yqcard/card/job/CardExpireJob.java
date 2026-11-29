package cn.yqcard.card.job;

import cn.yqcard.common.Yq;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日 00:10 卡到期处理 + 到期提醒。逻辑在 {@link CardExpireService}。 */
@Component
public class CardExpireJob {
    private final CardExpireService service;

    public CardExpireJob(CardExpireService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 10 0 * * ?")
    public void run() {
        service.run(Yq.today());
    }
}
