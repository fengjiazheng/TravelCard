package cn.yqcard.trade.spi;

import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link ProductSpiImpl}：正常路径 + 不存在的 id 返回空；listPriceRules 只返回启用规则、按渠道过滤。 */
class ProductSpiImplTest extends TradeCardTestBase {
    @Autowired
    ProductSpi productSpi;

    @Test
    void getProductReturnsAllStates() {
        Optional<ProductBrief> p = productSpi.getProduct(1);
        assertThat(p).isPresent();
        assertThat(p.get().productName()).isEqualTo("阳泉文旅权益年卡 2027");
        assertThat(p.get().validDays()).isEqualTo(365);
        assertThat(p.get().realnameLimitDays()).isEqualTo(90);
        assertThat(p.get().status()).isEqualTo(1);

        // 下架产品也返回（调用方自己看 status）
        jdbc.update("UPDATE t_card_product SET status = 0 WHERE id = 1");
        assertThat(productSpi.getProduct(1).get().status()).isZero();

        assertThat(productSpi.getProduct(999999)).isEmpty();
    }

    @Test
    void getPriceRuleReturnsAllStates() {
        int sold = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class);
        PriceRuleBrief r = productSpi.getPriceRule(4).orElseThrow();
        assertThat(r.productId()).isEqualTo(1);
        assertThat(r.channelType()).isEqualTo(3);
        assertThat(r.price().compareTo(bd("49.00"))).isZero();
        assertThat(r.minQty()).isEqualTo(1);
        assertThat(r.maxQty()).isZero();
        assertThat(r.stockLimit()).isEqualTo(3000);
        assertThat(r.soldCount()).isEqualTo(sold);
        assertThat(r.status()).isEqualTo(1);

        jdbc.update("UPDATE t_price_rule SET status = 0 WHERE id = 4");
        assertThat(productSpi.getPriceRule(4).get().status()).isZero();

        assertThat(productSpi.getPriceRule(999999)).isEmpty();
    }

    @Test
    void listPriceRulesOnlyEnabledAndSortedByChannelThenMinQty() {
        jdbc.update("UPDATE t_price_rule SET status = 0 WHERE id = 3"); // 工会 ≥1 万张 的规则停用

        List<PriceRuleBrief> all = productSpi.listPriceRules(1, null);
        assertThat(all).extracting(PriceRuleBrief::id).containsExactly(2L, 1L, 4L);

        List<PriceRuleBrief> union = productSpi.listPriceRules(1, 1);
        assertThat(union).extracting(PriceRuleBrief::id).containsExactly(2L);

        // 恢复后再看一次：同渠道按 minQty 升序
        jdbc.update("UPDATE t_price_rule SET status = 1 WHERE id = 3");
        assertThat(productSpi.listPriceRules(1, 1)).extracting(PriceRuleBrief::minQty).containsExactly(1, 10000);
        assertThat(productSpi.listPriceRules(1, 2)).extracting(PriceRuleBrief::id).containsExactly(1L);
        assertThat(productSpi.listPriceRules(999999, null)).isEmpty();
    }
}
