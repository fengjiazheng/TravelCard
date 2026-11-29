package cn.yqcard.trade.spi;

import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.refund.TradeRefundService;
import org.springframework.stereotype.Service;

/** {@link TradeSpi} 实现：被 card 模块的定时任务、trade 自己的下单 / 关单调用。 */
@Service
public class TradeSpiImpl implements TradeSpi {
    private final TradeRefundService refundService;

    public TradeSpiImpl(TradeRefundService refundService) {
        this.refundService = refundService;
    }

    @Override
    public void autoRefundUnrealname(long cardId, long orderId) {
        refundService.autoRefund(cardId, orderId, TradeTypes.REFUND_SYSTEM_UNREALNAME);
    }

    @Override
    public void autoRefundStudentRejected(long cardId, long orderId) {
        refundService.autoRefund(cardId, orderId, TradeTypes.REFUND_SYSTEM_STUDENT_TIMEOUT);
    }

    @Override
    public void releaseStock(long priceRuleId, int qty) {
        refundService.releaseStock(priceRuleId, qty);
    }
}
