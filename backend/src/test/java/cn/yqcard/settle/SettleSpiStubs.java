package cn.yqcard.settle;

import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.BillableRecord;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 测试用 SPI 替身（JDBC 版，无 Spring 注解）。
 *
 * <p>由 {@link SettleSpiFallbackAutoConfig} 以 {@code @ConditionalOnMissingBean} 注册：
 * verify / card 模块的真实实现不存在时才生效，合并后自动让位。
 *
 * <p>口径（与文档 5.9.3 一致，供测试造数时对照）：
 * <ul>
 *   <li>可结算记录 = status=1（有效）且 settle_exclude=0（计费）且 statement_id IS NULL（未挂单）；</li>
 *   <li>封顶回看 = 该卡自 since 起（按 verify_date）全部有效、计费记录，按核销时间升序，含已结算的；</li>
 *   <li>attachStatement 只改 statement_id；markSettled 把挂在该结算单上的有效记录 settle_status 置 1。</li>
 * </ul>
 * 只实现 settle / platform 会用到的方法，其余方法直接抛 {@link UnsupportedOperationException}。
 */
final class SettleSpiStubs {

    private SettleSpiStubs() {
    }

    /** 测试里需要「很久以前」作为起点时用。 */
    static final LocalDate EPOCH = LocalDate.of(2000, 1, 1);

    private static final String BILLABLE_COLUMNS =
            "r.id, r.card_id, r.card_no, r.holder_mask, r.merchant_id, r.merchant_name, r.verify_time, r.verify_type, r.settle_price";

    static BillableRecord mapBillable(ResultSet rs, int i) throws SQLException {
        return new BillableRecord(
                rs.getLong("id"), rs.getLong("card_id"), rs.getString("card_no"), rs.getString("holder_mask"),
                rs.getLong("merchant_id"), rs.getString("merchant_name"),
                rs.getObject("verify_time", LocalDateTime.class), rs.getInt("verify_type"),
                rs.getBigDecimal("settle_price"));
    }

    static class JdbcVerifyRecordSpi implements cn.yqcard.framework.spi.VerifyRecordSpi {
        private final JdbcTemplate jdbc;

        JdbcVerifyRecordSpi(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public List<BillableRecord> findBillable(long merchantId, LocalDate from, LocalDate to) {
            return jdbc.query("SELECT " + BILLABLE_COLUMNS + " FROM t_verify_record r"
                            + " WHERE r.merchant_id = ? AND r.status = 1 AND r.settle_exclude = 0"
                            + " AND r.statement_id IS NULL AND r.verify_date BETWEEN ? AND ?"
                            + " ORDER BY r.verify_time, r.id",
                    SettleSpiStubs::mapBillable, merchantId, from, to);
        }

        @Override
        public List<BillableRecord> findBillableByCardSince(long cardId, LocalDate since) {
            return jdbc.query("SELECT " + BILLABLE_COLUMNS + " FROM t_verify_record r"
                            + " WHERE r.card_id = ? AND r.status = 1 AND r.settle_exclude = 0"
                            + " AND r.verify_date >= ?"
                            + " ORDER BY r.verify_time, r.id",
                    SettleSpiStubs::mapBillable, cardId, since);
        }

        @Override
        public List<Long> findCardIdsWithBillableInRange(LocalDate from, LocalDate to) {
            return jdbc.queryForList("SELECT DISTINCT r.card_id FROM t_verify_record r"
                            + " WHERE r.status = 1 AND r.settle_exclude = 0 AND r.verify_date BETWEEN ? AND ?"
                            + " ORDER BY r.card_id",
                    Long.class, from, to);
        }

        @Override
        public void attachStatement(List<Long> recordIds, long statementId) {
            if (recordIds == null || recordIds.isEmpty()) {
                return;
            }
            String placeholders = String.join(",", Collections.nCopies(recordIds.size(), "?"));
            List<Object> args = new ArrayList<>();
            args.add(statementId);
            args.addAll(recordIds);
            jdbc.update("UPDATE t_verify_record SET statement_id = ? WHERE id IN (" + placeholders + ")", args.toArray());
        }

        @Override
        public void markSettled(long statementId) {
            jdbc.update("UPDATE t_verify_record SET settle_status = 1 WHERE statement_id = ? AND status = 1", statementId);
        }
    }

    static class JdbcMerchantSpi implements cn.yqcard.framework.spi.MerchantSpi {
        private final JdbcTemplate jdbc;
        private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

        JdbcMerchantSpi(JdbcTemplate jdbc, com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
            this.jdbc = jdbc;
            this.objectMapper = objectMapper;
        }

        @Override
        public Optional<MerchantBrief> findMerchant(long merchantId) {
            return jdbc.query("SELECT * FROM t_merchant WHERE id = ?", SettleSpiStubs::mapMerchant, merchantId)
                    .stream().findFirst();
        }

        @Override
        public List<MerchantBrief> listMerchants(Boolean enabledOnly) {
            String sql = "SELECT * FROM t_merchant" + (enabledOnly == null ? "" : " WHERE status = ?")
                    + " ORDER BY sort, id";
            return enabledOnly == null ? jdbc.query(sql, SettleSpiStubs::mapMerchant)
                    : jdbc.query(sql, SettleSpiStubs::mapMerchant, enabledOnly ? 1 : 0);
        }

        @Override
        public Optional<BenefitBrief> findBenefit(long merchantId, long productId) {
            return jdbc.query("SELECT * FROM t_benefit WHERE merchant_id = ? AND product_id = ?",
                    (rs, i) -> new BenefitBrief(
                            rs.getLong("id"), rs.getLong("merchant_id"), rs.getLong("product_id"),
                            rs.getInt("benefit_type"), rs.getBigDecimal("discount_rate"),
                            rs.getInt("limit_per_day"), rs.getInt("limit_per_year"),
                            parseList(rs.getString("exclude_dates")), rs.getBigDecimal("settle_price"),
                            rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class),
                            rs.getString("benefit_desc"), rs.getInt("status")),
                    merchantId, productId).stream().findFirst();
        }

        private List<String> parseList(String json) {
            if (json == null || json.isBlank()) {
                return List.of();
            }
            try {
                List<String> list = objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                });
                return list == null ? List.of() : list;
            } catch (Exception e) {
                return List.of();
            }
        }
    }

    static MerchantBrief mapMerchant(ResultSet rs, int i) throws SQLException {
        BigDecimal lng = rs.getBigDecimal("lng");
        BigDecimal lat = rs.getBigDecimal("lat");
        return new MerchantBrief(
                rs.getLong("id"), rs.getString("merchant_name"), rs.getInt("merchant_type"), rs.getString("tier"),
                rs.getString("region_name"), rs.getString("address"),
                lng == null ? null : lng.doubleValue(), lat == null ? null : lat.doubleValue(),
                rs.getString("open_time"), rs.getString("phone"), rs.getString("cover_imgs"), rs.getString("intro"),
                rs.getInt("sort"), rs.getInt("status"));
    }

    /** 只支持 findById / findByCardNo（封顶算法取卡的起算日用）；持卡人字段来自 t_card_holder 的左连接。 */
    static class JdbcCardSpi implements CardSpi {
        private final JdbcTemplate jdbc;

        JdbcCardSpi(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public Optional<CardBrief> findById(long cardId) {
            return jdbc.query(cardSql() + " WHERE c.id = ?", SettleSpiStubs::mapCard, cardId).stream().findFirst();
        }

        @Override
        public Optional<CardBrief> findByCardNo(String cardNo) {
            return jdbc.query(cardSql() + " WHERE c.card_no = ?", SettleSpiStubs::mapCard, cardNo).stream().findFirst();
        }

        private static String cardSql() {
            return "SELECT c.*, h.real_name, h.id_card_tail, h.verify_status AS h_verify_status,"
                    + " h.auth_status AS h_auth_status, h.delete_status AS h_delete_status"
                    + " FROM t_card c LEFT JOIN t_card_holder h ON h.id = c.holder_id";
        }

        @Override
        public List<CardBrief> listByOrder(long orderId) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public List<Long> createPendingCardsForOrder(long orderId, long productId, int channelType, int qty) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public long createPendingCardFromRedeem(long channelOrderId, long productId) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public long createActiveCardForBatch(SpiModels.BatchOpenCmd cmd) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public void renew(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public void activateAfterDiffPay(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public void markRefunded(long cardId) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public void onVerifySuccess(long cardId) {
            throw new UnsupportedOperationException("test stub");
        }

        @Override
        public void onVerifyCancelled(long cardId) {
            throw new UnsupportedOperationException("test stub");
        }
    }

    static CardBrief mapCard(ResultSet rs, int i) throws SQLException {
        Long orderId = rs.getObject("order_id", Long.class);
        Long channelOrderId = rs.getObject("channel_order_id", Long.class);
        Long holderId = rs.getObject("holder_id", Long.class);
        String realName = rs.getString("real_name");
        return new CardBrief(
                rs.getLong("id"), rs.getString("card_no"), rs.getLong("product_id"),
                orderId, channelOrderId, rs.getInt("channel_type"), rs.getInt("source_type"), holderId,
                rs.getInt("status"),
                rs.getObject("realname_deadline", LocalDate.class), rs.getObject("start_date", LocalDate.class),
                rs.getObject("expire_date", LocalDate.class), rs.getInt("verify_count"),
                realName == null ? null : Yq.Masks.name(realName), rs.getString("id_card_tail"),
                rs.getObject("h_verify_status", Integer.class), rs.getObject("h_auth_status", Integer.class),
                rs.getObject("h_delete_status", Integer.class));
    }
}
