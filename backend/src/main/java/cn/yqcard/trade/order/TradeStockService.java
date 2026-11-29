package cn.yqcard.trade.order;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.product.PriceRuleStockMapper;
import org.springframework.stereotype.Service;

/** 价格规则库存：下单原子扣减（文档 5.1.3；回补在 TradeRefundService.releaseStock）。加入调用方事务。 */
@Service
public class TradeStockService {
    private final PriceRuleStockMapper stockMapper;

    public TradeStockService(PriceRuleStockMapper stockMapper) {
        this.stockMapper = stockMapper;
    }

    /** 扣减 qty；库存不足或规则已停用 → 5002「该价格已售罄」。售罄时顺带把规则置 0。 */
    public void deduct(long priceRuleId, int qty) {
        if (stockMapper.deduct(priceRuleId, qty) == 0) {
            throw new BizException(ErrorCode.STOCK_OUT);
        }
    }
}
