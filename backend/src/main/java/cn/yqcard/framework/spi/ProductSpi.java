package cn.yqcard.framework.spi;

import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;

import java.util.List;
import java.util.Optional;

/** 卡产品与价格规则查询（trade 模块实现）。 */
public interface ProductSpi {
    Optional<ProductBrief> getProduct(long productId);

    Optional<PriceRuleBrief> getPriceRule(long priceRuleId);

    /** channelType 为 null 时返回全部渠道的价格规则。 */
    List<PriceRuleBrief> listPriceRules(long productId, Integer channelType);
}
