package cn.yqcard.card.job;

import cn.yqcard.common.Yq;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日 02:10 兑换码卡作废。逻辑在 {@link CardRedeemVoidService}。 */
@Component
public class CardRedeemVoidJob {
    private final CardRedeemVoidService service;

    public CardRedeemVoidJob(CardRedeemVoidService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 10 2 * * ?")
    public void run() {
        service.run(Yq.today());
    }
}
