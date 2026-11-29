package cn.yqcard.verify.service.spi;

import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** MerchantSpi：5 个方法（含 Contract 里的拒绝 / 空结果路径）。真实实现出现后替身自动让位。 */
class MerchantSpiTest extends VerifyTestBase {

    @Test
    void realImplementationReplacesJdbcFallback() {
        assertThat(merchantSpi).isInstanceOf(MerchantSpiImpl.class);
    }

    @Test
    void findMerchantMapsSeedRow() {
        MerchantBrief m = merchantSpi.findMerchant(1L).orElseThrow();
        assertThat(m.id()).isEqualTo(1L);
        assertThat(m.merchantName()).isEqualTo("娘子关景区");
        assertThat(m.merchantType()).isEqualTo(1);
        assertThat(m.tier()).isEqualTo("A");
        assertThat(m.regionName()).isEqualTo("平定县");
        assertThat(m.sort()).isEqualTo(1);
        assertThat(m.status()).isEqualTo(1);
        assertThat(m.lng()).isNull();
    }

    @Test
    void findMerchantMissingIsEmpty() {
        assertThat(merchantSpi.findMerchant(999L)).isEmpty();
    }

    @Test
    void listMerchantsFiltersByStatusAndKeepsSortOrder() {
        List<MerchantBrief> enabled = merchantSpi.listMerchants(true);
        assertThat(enabled).extracting(MerchantBrief::id).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);

        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 3");

        assertThat(merchantSpi.listMerchants(true)).extracting(MerchantBrief::id)
                .containsExactly(1L, 2L, 4L, 5L, 6L);
        assertThat(merchantSpi.listMerchants(false)).extracting(MerchantBrief::id).containsExactly(3L);
        List<MerchantBrief> all = merchantSpi.listMerchants(null);
        assertThat(all).hasSize(6);
        assertThat(all).extracting(MerchantBrief::id).contains(3L);
    }

    @Test
    void findBenefitMapsPriceAndExcludeDates() {
        BenefitBrief b = merchantSpi.findBenefit(1L, 1L).orElseThrow();
        assertThat(b.id()).isEqualTo(1L);
        assertThat(b.merchantId()).isEqualTo(1L);
        assertThat(b.productId()).isEqualTo(1L);
        assertThat(b.benefitType()).isEqualTo(1);
        assertThat(b.settlePrice().compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(b.limitPerDay()).isEqualTo(1);
        assertThat(b.limitPerYear()).isZero();
        assertThat(b.excludeDates()).containsExactly("10-01~10-07");
        assertThat(b.status()).isEqualTo(1);
        assertThat(b.validFrom()).isNull();
        assertThat(b.validTo()).isNull();
    }

    @Test
    void findBenefitWithNullJsonColumnGivesEmptyList() {
        BenefitBrief b = merchantSpi.findBenefit(3L, 1L).orElseThrow();
        assertThat(b.excludeDates()).isNotNull().isEmpty();
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().benefitType()).isEqualTo(VerifyTypes.BENEFIT_DISCOUNT);
    }

    @Test
    void findBenefitMissingIsEmpty() {
        assertThat(merchantSpi.findBenefit(999L, 1L)).isEmpty();
        assertThat(merchantSpi.findBenefit(1L, 999L)).isEmpty();
    }
}
