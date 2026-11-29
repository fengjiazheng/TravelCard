package cn.yqcard.verify;

import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 基座冒烟（Manager 持有，只读）：四个 Mapper 能用、SPI 测试替身就位、造数方法可用、动态码格式正确。
 */
class VerifyFoundationTest extends VerifyTestBase {

    @Test
    void mappersAndMerchantSpiSeeSeedData() {
        assertThat(merchantMapper.selectCount(null)).isEqualTo(6);
        assertThat(benefitMapper.selectCount(null)).isEqualTo(6);
        assertThat(merchantSpi.listMerchants(true)).hasSize(6);
        assertThat(merchantSpi.findMerchant(1L)).isPresent();
        BenefitBrief benefit = merchantSpi.findBenefit(1L, 1L).orElseThrow();
        assertThat(benefit.settlePrice().compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(benefit.excludeDates()).containsExactly("10-01~10-07");
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().benefitType()).isEqualTo(VerifyTypes.BENEFIT_DISCOUNT);
    }

    @Test
    void fixturesAreVisibleThroughCardSpi() {
        long holderId = insertHolder("mock_foundation");
        String cardNo = uniqueCardNo();
        assertThat(cardNo).hasSize(12).startsWith("YQ26");
        long cardId = insertCard(cardNo, holderId, 1);
        CardBrief card = cardSpi.findById(cardId).orElseThrow();
        assertThat(card.cardNo()).isEqualTo(cardNo);
        assertThat(card.status()).isEqualTo(1);
        assertThat(card.holderMask()).isEqualTo("张 *");
        assertThat(card.holderVerifyStatus()).isEqualTo(1);
        assertThat(card.verifyCount()).isZero();
        assertThat(card.isUsableForVerify()).isTrue();

        long accountId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        assertThat(verifyAccountMapper.selectById(accountId).getPwdChanged()).isEqualTo(1);
        assertThat(newTicketToken(1L)).isNotBlank();
        assertThat(newManagerToken(1L)).isNotBlank();
    }

    @Test
    void dynamicCodeFollowsDocFormat() {
        String code = dynamicCode(uniqueCardNo(), 0);
        assertThat(code).matches("[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}");
        assertThat(code).hasSize(14);
    }
}
