package cn.yqcard.trade;

import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.platform.crypto.CryptoService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * 测试上下文里的跨模块 SPI 替身（只在测试 classpath，主程序看不到）。
 *
 * <p>trade / card 模块依赖工会模块的 {@link ChannelSpi} 与核销域的 {@link MerchantSpi}；本 worktree 里
 * 没有它们的实现时用只读 JDBC 替身（能看见测试里用 JDBC 造的数据），合并后上下文里出现真实实现则自动让位
 * （{@code @ConditionalOnMissingBean}）。
 * 类名已登记在 META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports，
 * 对本 worktree 的所有测试上下文生效（包括脚手架自带的测试）。
 */
@AutoConfiguration
public class TradeCardSpiFallbackAutoConfig {

    @Bean
    @ConditionalOnMissingBean(ChannelSpi.class)
    ChannelSpi tradeFallbackChannelSpi(JdbcTemplate jdbcTemplate, CryptoService cryptoService) {
        return new JdbcChannelSpi(jdbcTemplate, cryptoService);
    }

    @Bean
    @ConditionalOnMissingBean(MerchantSpi.class)
    MerchantSpi tradeFallbackMerchantSpi(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new JdbcMerchantSpi(jdbcTemplate, objectMapper);
    }

    /** 只读替身：voidRedeemCodeByCard 是写操作，由工会模块实现；需要断言它被调用的测试请 @Import 记录桩。 */
    static class JdbcChannelSpi implements ChannelSpi {
        private final JdbcTemplate jdbc;
        private final CryptoService crypto;

        JdbcChannelSpi(JdbcTemplate jdbc, CryptoService crypto) {
            this.jdbc = jdbc;
            this.crypto = crypto;
        }

        @Override
        public void voidRedeemCodeByCard(long cardId, String reason) {
            throw new UnsupportedOperationException("ChannelSpi.voidRedeemCodeByCard 由工会模块实现");
        }

        @Override
        public Optional<ChannelBrief> findChannel(long channelId) {
            return jdbc.query("SELECT * FROM t_channel WHERE id = ?", (rs, n) -> {
                String mobile = rs.getString("contact_mobile");
                String masked = "****";
                if (mobile != null && !mobile.isBlank()) {
                    try {
                        masked = cn.yqcard.common.Yq.Masks.mobile(crypto.decrypt(mobile));
                    } catch (IllegalStateException e) {
                        // 测试里直接写明文手机号的情况
                        masked = cn.yqcard.common.Yq.Masks.mobile(mobile);
                    }
                }
                return new ChannelBrief(rs.getLong("id"), rs.getString("channel_name"),
                        rs.getInt("unit_type"), rs.getString("contact_name"), masked,
                        rs.getString("invite_code"), rs.getInt("status"));
            }, channelId).stream().findFirst();
        }
    }

    /** 只读替身：读 verify 模块的 t_merchant / t_benefit。 */
    static class JdbcMerchantSpi implements MerchantSpi {
        private final JdbcTemplate jdbc;
        private final ObjectMapper objectMapper;
        private final RowMapper<MerchantBrief> merchantMapper = (rs, n) -> new MerchantBrief(
                rs.getLong("id"),
                rs.getString("merchant_name"),
                rs.getInt("merchant_type"),
                rs.getString("tier"),
                rs.getString("region_name"),
                rs.getString("address"),
                rs.getBigDecimal("lng") == null ? null : rs.getBigDecimal("lng").doubleValue(),
                rs.getBigDecimal("lat") == null ? null : rs.getBigDecimal("lat").doubleValue(),
                rs.getString("open_time"),
                rs.getString("phone"),
                rs.getString("cover_imgs"),
                rs.getString("intro"),
                rs.getInt("sort"),
                rs.getInt("status"));
        private final RowMapper<BenefitBrief> benefitMapper = (rs, n) -> mapBenefit(rs);

        JdbcMerchantSpi(JdbcTemplate jdbc, ObjectMapper objectMapper) {
            this.jdbc = jdbc;
            this.objectMapper = objectMapper;
        }

        @Override
        public Optional<MerchantBrief> findMerchant(long merchantId) {
            return jdbc.query("SELECT * FROM t_merchant WHERE id = ?", merchantMapper, merchantId).stream().findFirst();
        }

        @Override
        public List<MerchantBrief> listMerchants(Boolean enabledOnly) {
            String sql = "SELECT * FROM t_merchant" + (Boolean.TRUE.equals(enabledOnly) ? " WHERE status = 1" : "")
                    + " ORDER BY sort, id";
            return jdbc.query(sql, merchantMapper);
        }

        @Override
        public Optional<BenefitBrief> findBenefit(long merchantId, long productId) {
            return jdbc.query("SELECT * FROM t_benefit WHERE merchant_id = ? AND product_id = ?", benefitMapper,
                    merchantId, productId).stream().findFirst();
        }

        private BenefitBrief mapBenefit(ResultSet rs) throws SQLException {
            String json = rs.getString("exclude_dates");
            List<String> excludeDates = null;
            if (json != null && !json.isBlank()) {
                try {
                    excludeDates = objectMapper.readValue(json, new TypeReference<List<String>>() {
                    });
                } catch (IOException e) {
                    throw new IllegalStateException("exclude_dates 不是合法 JSON", e);
                }
            }
            return new BenefitBrief(
                    rs.getLong("id"),
                    rs.getLong("merchant_id"),
                    rs.getLong("product_id"),
                    rs.getInt("benefit_type"),
                    rs.getBigDecimal("discount_rate"),
                    rs.getInt("limit_per_day"),
                    rs.getInt("limit_per_year"),
                    excludeDates,
                    rs.getBigDecimal("settle_price"),
                    rs.getDate("valid_from") == null ? null : rs.getDate("valid_from").toLocalDate(),
                    rs.getDate("valid_to") == null ? null : rs.getDate("valid_to").toLocalDate(),
                    rs.getString("benefit_desc"),
                    rs.getInt("status"));
        }
    }
}
