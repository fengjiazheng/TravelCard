package cn.yqcard.channel;

import cn.yqcard.common.BizException;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 测试替身自检：{@link CardSpiFallbackAutoConfig} 提供的 JDBC 替身按文档语义读写真实表，
 * 这样依赖它们的业务测试（进度统计、名单去重、兑换开卡）跑的是真实数据。
 */
class ChannelSpiFallbackTest extends ChannelTestBase {

    @Test
    void cardSpiReadsCardsCreatedByJdbcAndOpensRedeemCard() {
        long cardId = insertCard(99L, null, 2, 0, 0);
        Optional<CardBrief> found = cardSpi.findById(cardId);
        assertThat(found).isPresent();
        assertThat(found.get().status()).isZero();
        assertThat(found.get().sourceType()).isEqualTo(2);
        assertThat(found.get().expireDate()).isEqualTo(cn.yqcard.common.Yq.expireDateOf(cn.yqcard.common.Yq.today()));

        long opened = cardSpi.createPendingCardFromRedeem(99L, 1L);
        CardBrief brief = cardSpi.findById(opened).orElseThrow();
        assertThat(brief.status()).isZero();
        assertThat(brief.sourceType()).isEqualTo(2);
        assertThat(brief.startDate()).isEqualTo(cn.yqcard.common.Yq.today());
        assertThat(brief.realnameDeadline()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(90));
        assertThat(brief.cardNo()).startsWith("YQ");
        assertThat(cardSpi.findById(opened).orElseThrow().channelOrderId()).isEqualTo(99L);
    }

    @Test
    void cardSpiBatchOpenEnforcesPerIdCardLimit() {
        String idCard = validIdCard("14030219900101001");
        BatchOpenCmd first = new BatchOpenCmd(7L, 1L, "张三", idCard, "13800090001");
        long a = cardSpi.createActiveCardForBatch(first);
        assertThat(cardSpi.findById(a).orElseThrow().status()).isEqualTo(1);
        assertThat(cardSpi.findById(a).orElseThrow().sourceType()).isEqualTo(3);
        assertThat(cardSpi.findById(a).orElseThrow().holderMask()).isEqualTo("张 *");
        assertThat(count("SELECT COUNT(*) FROM t_card_holder WHERE id_card_hash = ?", crypto.sha256Hex(idCard)))
                .isEqualTo(1);

        // 文档 5.3.2 规则 6：本团购单内该证件尚未成功开卡 → 同一张单的第 2 张被拒
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(first))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("本单已为该证件开卡");
        // 规则 5：换一张团购单可以再开一张（一证两卡），第 3 张才超限
        BatchOpenCmd secondOrder = new BatchOpenCmd(8L, 1L, "张三", idCard, "13800090001");
        long b = cardSpi.createActiveCardForBatch(secondOrder);
        assertThat(b).isNotEqualTo(a);
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(9L, 1L, "张三", idCard, "13800090001")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("该身份证已持有 2 张卡");
        if (cardSpiIsJdbcStub()) {
            // 调用记录只对 JDBC 替身有效
            assertThat(JdbcCardSpi.batchCalls()).hasSize(4);
            assertThat(JdbcCardSpi.batchCalls().get(0).channelOrderId()).isEqualTo(7L);
            assertThat(JdbcCardSpi.batchCalls().get(0).productId()).isEqualTo(1L);
        }
    }

    @Test
    void productSpiMirrorsSeedData() {
        Optional<ProductBrief> product = productSpi.getProduct(1L);
        assertThat(product).isPresent();
        assertThat(product.get().status()).isEqualTo(1);
        assertThat(productSpi.getProduct(999L)).isEmpty();

        List<PriceRuleBrief> unionRules = productSpi.listPriceRules(1L, 1);
        assertThat(unionRules).hasSize(2);
        assertThat(unionRules.get(0).price().compareTo(new BigDecimal("93.00"))).isZero();
        assertThat(unionRules.get(0).minQty()).isEqualTo(1);
        assertThat(unionRules.get(1).price().compareTo(new BigDecimal("88.00"))).isZero();
        assertThat(unionRules.get(1).minQty()).isEqualTo(10_000);
        assertThat(productSpi.listPriceRules(1L, null)).hasSize(4);
        assertThat(productSpi.getPriceRule(2L)).isPresent();
    }
}
