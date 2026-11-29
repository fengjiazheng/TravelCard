package cn.yqcard.trade.product;

import cn.yqcard.common.BizException;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.product.vo.ProductVos.MerchantVo;
import cn.yqcard.trade.product.vo.ProductVos.PriceVo;
import cn.yqcard.trade.product.vo.ProductVos.ProductDetailVo;
import cn.yqcard.trade.product.vo.ProductVos.ProductSummaryVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 用户端产品查询（#2 产品列表、#3 产品详情）。公开 GET，不需要登录。 */
@Service
public class ProductUserService {
    private final CardProductMapper productMapper;
    private final PriceRuleMapper ruleMapper;
    private final MerchantSpi merchantSpi;

    public ProductUserService(CardProductMapper productMapper, PriceRuleMapper ruleMapper, MerchantSpi merchantSpi) {
        this.productMapper = productMapper;
        this.ruleMapper = ruleMapper;
        this.merchantSpi = merchantSpi;
    }

    /** 只列上架产品，按 sort、id 升序；prices 只取启用规则。 */
    public List<ProductSummaryVo> listOnShelf() {
        List<CardProductEntity> products = productMapper.selectList(new LambdaQueryWrapper<CardProductEntity>()
                .eq(CardProductEntity::getStatus, 1)
                .orderByAsc(CardProductEntity::getSort)
                .orderByAsc(CardProductEntity::getId));
        Map<Long, List<PriceRuleEntity>> rulesByProduct = enabledRules(products.stream()
                .map(CardProductEntity::getId).toList());
        List<ProductSummaryVo> result = new ArrayList<>();
        for (CardProductEntity p : products) {
            result.add(new ProductSummaryVo(p.getId(), p.getProductName(), p.getBenefitDesc(), p.getValidDays(),
                    p.getRealnameLimitDays(), toPriceVos(rulesByProduct.getOrDefault(p.getId(), List.of()))));
        }
        return result;
    }

    /** 产品不存在或已下架 → 1001「该产品已下架」。 */
    public ProductDetailVo detail(long productId) {
        CardProductEntity p = productMapper.selectById(productId);
        if (p == null || p.getStatus() == null || p.getStatus() != 1) {
            throw BizException.param("该产品已下架");
        }
        List<PriceRuleEntity> rules = ruleMapper.selectList(new LambdaQueryWrapper<PriceRuleEntity>()
                .eq(PriceRuleEntity::getProductId, productId)
                .eq(PriceRuleEntity::getStatus, 1)
                .orderByAsc(PriceRuleEntity::getChannelType)
                .orderByAsc(PriceRuleEntity::getMinQty)
                .orderByAsc(PriceRuleEntity::getId));
        return new ProductDetailVo(p.getId(), p.getProductName(), p.getBenefitDesc(), p.getUsageRules(),
                p.getRefundRuleText(), p.getValidDays(), p.getRealnameLimitDays(), toPriceVos(rules), merchants(productId));
    }

    private Map<Long, List<PriceRuleEntity>> enabledRules(List<Long> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        List<PriceRuleEntity> rules = ruleMapper.selectList(new LambdaQueryWrapper<PriceRuleEntity>()
                .in(PriceRuleEntity::getProductId, productIds)
                .eq(PriceRuleEntity::getStatus, 1)
                .orderByAsc(PriceRuleEntity::getChannelType)
                .orderByAsc(PriceRuleEntity::getMinQty)
                .orderByAsc(PriceRuleEntity::getId));
        return rules.stream().collect(Collectors.groupingBy(PriceRuleEntity::getProductId));
    }

    static List<PriceVo> toPriceVos(List<PriceRuleEntity> rules) {
        return rules.stream().map(r -> new PriceVo(r.getId(), r.getChannelType(),
                TradeTypes.channelName(r.getChannelType()), r.getPrice(), noteOf(r), soldOut(r))).toList();
    }

    /** 工会规则 minQty ≤ 1 为空串，否则「≥N 张」；学生规则「限量 N 张 · 需上传学生证」；市民规则空串。 */
    private static String noteOf(PriceRuleEntity r) {
        if (r.getChannelType() == TradeTypes.CHANNEL_UNION) {
            return r.getMinQty() <= 1 ? "" : "≥" + r.getMinQty() + " 张";
        }
        if (r.getChannelType() == TradeTypes.CHANNEL_STUDENT) {
            return "限量 " + r.getStockLimit() + " 张 · 需上传学生证";
        }
        return "";
    }

    static boolean soldOut(PriceRuleEntity r) {
        return r.getStockLimit() > 0 && r.getSoldCount() >= r.getStockLimit();
    }

    /** 权益景区：启用商户 × 本产品的启用权益。 */
    private List<MerchantVo> merchants(long productId) {
        List<MerchantVo> result = new ArrayList<>();
        for (MerchantBrief m : merchantSpi.listMerchants(true)) {
            BenefitBrief b = merchantSpi.findBenefit(m.id(), productId)
                    .filter(x -> x.status() == 1)
                    .orElse(null);
            if (b == null) {
                continue;
            }
            result.add(new MerchantVo(m.id(), m.merchantName(), m.tier(), m.regionName(), b.benefitDesc()));
        }
        return result;
    }
}
