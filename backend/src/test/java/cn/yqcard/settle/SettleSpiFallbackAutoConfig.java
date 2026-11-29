package cn.yqcard.settle;

import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.VerifyRecordSpi;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试上下文里的跨模块 SPI 替身（只在测试 classpath，主程序看不到）。
 *
 * <p>worktree 里只有 settle / platform 模块，核销域（{@link VerifyRecordSpi} / {@link MerchantSpi}）与卡域
 * （{@link CardSpi}）的真实实现不存在。这里用 JDBC 直接读表提供替身，让 Spring 上下文能启动；
 * 合并进主仓库后真实实现存在，{@code @ConditionalOnMissingBean} 让替身自动不注册，合并后的测试跑的是真实对接。
 *
 * <p>替身实现在 {@link SettleSpiStubs}。类名登记在
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports，对本 worktree 的所有测试上下文生效。
 */
@AutoConfiguration
public class SettleSpiFallbackAutoConfig {

    @Bean
    @ConditionalOnMissingBean(VerifyRecordSpi.class)
    public VerifyRecordSpi settleFallbackVerifyRecordSpi(JdbcTemplate jdbc) {
        return new SettleSpiStubs.JdbcVerifyRecordSpi(jdbc);
    }

    @Bean
    @ConditionalOnMissingBean(MerchantSpi.class)
    public MerchantSpi settleFallbackMerchantSpi(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        return new SettleSpiStubs.JdbcMerchantSpi(jdbc, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(CardSpi.class)
    public CardSpi settleFallbackCardSpi(JdbcTemplate jdbc) {
        return new SettleSpiStubs.JdbcCardSpi(jdbc);
    }
}
