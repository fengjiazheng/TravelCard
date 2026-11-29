package cn.yqcard.trade.product.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 产品 / 价格规则接口的出参（record，不直接返回实体）。 */
public final class ProductVos {
    private ProductVos() {
    }

    /** 价格规则（用户端展示）。 */
    public record PriceVo(long priceRuleId, int channelType, String channelName, BigDecimal price, String note,
                          boolean soldOut) {
    }

    /** #2 产品列表项。 */
    public record ProductSummaryVo(long id, String productName, String benefitDesc, int validDays,
                                   int realnameLimitDays, List<PriceVo> prices) {
    }

    /** #3 权益景区（读 verify 模块的商户与权益配置）。 */
    public record MerchantVo(long id, String name, String tier, String regionName, String benefitDesc) {
    }

    /** #3 产品详情。 */
    public record ProductDetailVo(long id, String productName, String benefitDesc, String usageRules,
                                  String refundRuleText, int validDays, int realnameLimitDays,
                                  List<PriceVo> prices, List<MerchantVo> merchants) {
    }

    /** #51 / #54 价格规则（后台，含停用，带 soldCount）。 */
    public record AdminPriceRuleVo(long id, long productId, int channelType, String channelName, BigDecimal price,
                                   int minQty, int maxQty, int stockLimit, int soldCount, LocalDateTime startTime,
                                   LocalDateTime endTime, int status) {
    }

    /** #51 产品（后台，prices 含全部规则）。 */
    public record AdminProductVo(long id, long goodsId, String productName, int validDays, int realnameLimitDays,
                                 String benefitDesc, String usageRules, String refundRuleText, int status, int sort,
                                 LocalDateTime createTime, LocalDateTime updateTime, List<AdminPriceRuleVo> prices) {
    }

    /** #52 返回。 */
    public record ProductCreatedVo(long id, long goodsId) {
    }
}
