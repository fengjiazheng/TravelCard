package cn.yqcard.trade.event;

import cn.yqcard.mall.pay.OrderPaidEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 支付成功事件监听（文档 3.2.1）：只做一行转发；任何异常只记日志 + 告警，不向外抛
 * （处理失败不能影响支付回调返回），处理失败的订单由 5 分钟任务补开。
 */
@Component
public class TradePaidEventListener {
    private static final Logger log = LoggerFactory.getLogger(TradePaidEventListener.class);

    private final TradePaidEventProcessor processor;

    public TradePaidEventListener(TradePaidEventProcessor processor) {
        this.processor = processor;
    }

    @EventListener
    public void on(OrderPaidEvent event) {
        try {
            processor.process(event.orderNo());
        } catch (RuntimeException e) {
            log.error("支付成功事件处理失败，等待补开 orderNo={}", event.orderNo(), e);
        }
    }
}
