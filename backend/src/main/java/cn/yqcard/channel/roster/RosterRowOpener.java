package cn.yqcard.channel.roster;

import cn.yqcard.channel.order.ChannelOrderEntity;
import cn.yqcard.channel.order.ChannelOrderService;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 名单逐行开卡（独立 bean，才能让 REQUIRES_NEW 经过代理生效）：能开的先开，失败行不影响其他行。
 *
 * <p>持卡人明文只在 {@link BatchOpenCmd} 里一次性传给卡模块，它的 toString 已脱敏，不落日志。
 */
@Slf4j
@Service
public class RosterRowOpener {
    private final CardSpi cardSpi;
    private final ChannelOrderService orderService;

    public RosterRowOpener(CardSpi cardSpi, ChannelOrderService orderService) {
        this.cardSpi = cardSpi;
        this.orderService = orderService;
    }

    /** 开一张「开卡即实名、直接有效」的卡（卡模块负责一证 2 张校验，失败抛 BizException）。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long open(ChannelOrderEntity order, String name, String mobile, String idCard) {
        long cardId = cardSpi.createActiveCardForBatch(
                new BatchOpenCmd(order.getId(), order.getProductId(), name, idCard, mobile));
        orderService.addActivatedCount(order.getId(), 1);
        log.debug("名单开卡成功 orderNo={} cardId={}", order.getOrderNo(), cardId);
        return cardId;
    }
}
