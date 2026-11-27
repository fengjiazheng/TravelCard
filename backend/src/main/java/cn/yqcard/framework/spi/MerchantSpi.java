package cn.yqcard.framework.spi;

import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;

import java.util.List;
import java.util.Optional;

/** 商户（景区）与权益配置查询（verify 模块实现）。被 trade / settle / platform 模块调用。 */
public interface MerchantSpi {
    Optional<MerchantBrief> findMerchant(long merchantId);

    /** enabledOnly 为 null 时返回全部。 */
    List<MerchantBrief> listMerchants(Boolean enabledOnly);

    /** 商户 × 卡产品的权益配置（含结算单价）。 */
    Optional<BenefitBrief> findBenefit(long merchantId, long productId);
}
