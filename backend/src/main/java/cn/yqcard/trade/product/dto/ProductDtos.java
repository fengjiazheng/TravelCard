package cn.yqcard.trade.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 产品 / 价格规则接口的入参（record）。 */
public final class ProductDtos {
    private ProductDtos() {
    }

    /** #52 / #53 产品入参；#53 时为 null 的字段保持不变。 */
    public record SaveProductReq(String productName, Integer validDays, Integer realnameLimitDays, String benefitDesc,
                                 String usageRules, String refundRuleText, Integer sort, Integer status) {
    }

    /**
     * #55 价格规则入参：id 有值为编辑、无值为新增。
     * superPassword 只用于修改学生卡限量时的超管二次确认，toString 已屏蔽。
     */
    public record SavePriceRuleReq(Long id, Long productId, Integer channelType, BigDecimal price, Integer minQty,
                                   Integer maxQty, Integer stockLimit, LocalDateTime startTime, LocalDateTime endTime,
                                   Integer status, String superPassword) {
        @Override
        public String toString() {
            return "SavePriceRuleReq[id=" + id + ", productId=" + productId + ", channelType=" + channelType + "]";
        }
    }
}
