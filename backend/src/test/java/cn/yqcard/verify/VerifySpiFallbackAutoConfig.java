package cn.yqcard.verify;

import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.platform.crypto.CryptoService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试上下文里的跨模块 SPI 替身（只在测试 classpath，主程序看不到）。
 *
 * <p>本模块依赖 card 模块的 {@link CardSpi}；本 worktree 里没有它的实现时用 JDBC 替身，
 * 合并后上下文里出现真实实现则自动让位（{@code @ConditionalOnMissingBean}）。
 * 类名登记在 {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}，
 * 对本 worktree 的所有测试上下文生效（包括脚手架自带的测试）。
 */
@AutoConfiguration
public class VerifySpiFallbackAutoConfig {

    @Bean
    @ConditionalOnMissingBean(CardSpi.class)
    CardSpi verifyFallbackCardSpi(JdbcTemplate jdbcTemplate, CryptoService cryptoService) {
        return new VerifyTestBase.JdbcCardSpi(jdbcTemplate, cryptoService);
    }

    @Bean
    @ConditionalOnMissingBean(MerchantSpi.class)
    MerchantSpi verifyFallbackMerchantSpi(JdbcTemplate jdbcTemplate) {
        return new VerifyTestBase.JdbcMerchantSpi(jdbcTemplate);
    }
}
