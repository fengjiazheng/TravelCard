package cn.yqcard.trade.spi;

import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.trade.product.CardProductMapper;
import cn.yqcard.trade.product.PriceRuleEntity;
import cn.yqcard.trade.product.PriceRuleMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * {@link ProductSpi} 实现：卡产品与价格规则查询（只读）。
 *
 * <p>getProduct / getPriceRule 不限状态（下架产品、停用规则也返回，调用方自己看 status）；
 * listPriceRules 只返回启用（status=1）的规则。
 */
@Service
public class ProductSpiImpl implements ProductSpi {

    private final CardProductMapper productMapper;
    private final PriceRuleMapper ruleMapper;

    public ProductSpiImpl(CardProductMapper productMapper, PriceRuleMapper ruleMapper) {
        this.productMapper = productMapper;
        this.ruleMapper = ruleMapper;
    }

    @Override
    public Optional<ProductBrief> getProduct(long productId) {
        return Optional.ofNullable(productMapper.selectById(productId)).map(p -> new ProductBrief(
                p.getId(), p.getProductName(), p.getValidDays(), p.getRealnameLimitDays(),
                p.getBenefitDesc(), p.getUsageRules(), p.getRefundRuleText(), p.getStatus()));
    }

    @Override
    public Optional<PriceRuleBrief> getPriceRule(long priceRuleId) {
        return Optional.ofNullable(ruleMapper.selectById(priceRuleId)).map(this::toBrief);
    }

    @Override
    public List<PriceRuleBrief> listPriceRules(long productId, Integer channelType) {
        List<PriceRuleEntity> rules = ruleMapper.selectList(new LambdaQueryWrapper<PriceRuleEntity>()
                .eq(PriceRuleEntity::getProductId, productId)
                .eq(PriceRuleEntity::getStatus, 1)
                .eq(channelType != null, PriceRuleEntity::getChannelType, channelType)
                .orderByAsc(PriceRuleEntity::getChannelType)
                .orderByAsc(PriceRuleEntity::getMinQty)
                .orderByAsc(PriceRuleEntity::getId));
        return rules.stream().map(this::toBrief).toList();
    }

    private PriceRuleBrief toBrief(PriceRuleEntity r) {
        return new PriceRuleBrief(r.getId(), r.getProductId(), r.getChannelType(), r.getPrice(), r.getMinQty(),
                r.getMaxQty(), r.getStockLimit(), r.getSoldCount(), r.getStatus());
    }
}
