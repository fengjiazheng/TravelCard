package cn.yqcard.channel;

import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.param.ParamService;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试上下文里的跨模块 SPI 替身（只在测试 classpath，主程序看不到）。
 *
 * <p>channel 依赖 card 模块的 {@link CardSpi} 与 trade 模块的 {@link ProductSpi}；本 worktree 里没有它们的实现时
 * 用 JDBC 替身（见 {@link ChannelTestBase}）：读写真实表，与「SPI 实现加入调用方事务」的真实语义一致，
 * 合并后上下文里出现真实实现则自动让位（{@code @ConditionalOnMissingBean}）。
 * 类名登记在 {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}，
 * 对本 worktree 的所有测试上下文生效（包括脚手架自带的测试）。
 */
@AutoConfiguration
public class ChannelSpiFallbackAutoConfig {

    @Bean
    @ConditionalOnMissingBean(CardSpi.class)
    CardSpi channelFallbackCardSpi(JdbcTemplate jdbcTemplate, CryptoService cryptoService, ParamService paramService) {
        return new ChannelTestBase.JdbcCardSpi(jdbcTemplate, cryptoService, paramService);
    }

    @Bean
    @ConditionalOnMissingBean(ProductSpi.class)
    ProductSpi channelFallbackProductSpi(JdbcTemplate jdbcTemplate) {
        return new ChannelTestBase.JdbcProductSpi(jdbcTemplate);
    }
}
