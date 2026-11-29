package cn.yqcard.settle.service;

import cn.yqcard.settle.SettleConsts;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结算模块对核销域表的只读查询（SPEC §6：读其它模块的表只用于查询）。
 *
 * <p>{@code VerifyRecordSpi} 只提供「有效、计费」的记录；结算明细要展示核销员 / 核销方式，
 * 红字冲减要找「被判不计费」的记录，这些只能直接读 t_verify_record / t_verify_account。
 * 本类不写任何表；核销记录的 statement_id / settle_status 只能经 VerifyRecordSpi 修改。
 */
@Component
public class SettleRecordLookup {

    static final String OPERATOR_SUPPLEMENT = "后台补录";

    private static final String EXCLUDED_COLUMNS =
            "r.id, r.merchant_id, r.card_id, r.card_no, r.holder_mask, r.verify_time, r.verify_type, r.settle_price,"
                    + " r.account_id, r.exclude_reason";

    private final JdbcTemplate jdbc;

    public SettleRecordLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 核销记录的展示补充信息。 */
    public record RecordExtra(long recordId, long accountId, int verifyType, boolean excluded, String operatorName) {
    }

    /** 被判「不计费」的有效记录（红字冲减的依据）。 */
    public record ExcludedRecord(long recordId, long merchantId, long cardId, String cardNo, String holderMask,
                                 LocalDateTime verifyTime, int verifyType, BigDecimal settlePrice, long accountId,
                                 String reason) {
    }

    /** 批量取核销员 / 核销方式 / 是否仍计费。 */
    public Map<Long, RecordExtra> extras(Collection<Long> recordIds) {
        if (recordIds == null || recordIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = recordIds.stream().distinct().toList();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT r.id, r.account_id, r.verify_type, r.settle_exclude,"
                + " a.real_name FROM t_verify_record r LEFT JOIN t_verify_account a ON a.id = r.account_id"
                + " WHERE r.id IN (" + placeholders + ")", ids.toArray());
        Map<Long, RecordExtra> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            long recordId = ((Number) row.get("id")).longValue();
            long accountId = ((Number) row.get("account_id")).longValue();
            int verifyType = ((Number) row.get("verify_type")).intValue();
            boolean excluded = ((Number) row.get("settle_exclude")).intValue() == 1;
            String realName = (String) row.get("real_name");
            String operator = accountId == 0 || verifyType == SettleConsts.VERIFY_TYPE_SUPPLEMENT
                    ? OPERATOR_SUPPLEMENT
                    : realName == null || realName.isBlank() ? "核销员#" + accountId : realName;
            result.put(recordId, new RecordExtra(recordId, accountId, verifyType, excluded, operator));
        }
        return result;
    }

    /** 挂在某张结算单上、已被判不计费、且还没有被红字冲减过的记录。 */
    public List<ExcludedRecord> excludedRecordsOfStatement(long statementId) {
        return jdbc.query("SELECT " + EXCLUDED_COLUMNS + " FROM t_verify_record r"
                        + " WHERE r.statement_id = ? AND r.status = 1 AND r.settle_exclude = 1"
                        + " AND NOT EXISTS (SELECT 1 FROM t_settle_item i WHERE i.item_type = 2"
                        + "   AND i.verify_record_id = r.id)"
                        + " ORDER BY r.verify_time, r.id",
                SettleRecordLookup::mapExcluded, statementId);
    }

    /**
     * 已确认 / 已付款结算单里后来被判「不计费」、尚未冲减的记录（文档 5.13 #10：
     * 已付款的结算单不回改，在下月结算单以红字行冲减）。
     */
    public List<ExcludedRecord> unreversedExcludedOfClosedStatements(long merchantId) {
        return jdbc.query("SELECT " + EXCLUDED_COLUMNS + " FROM t_verify_record r"
                        + " JOIN t_settle_statement s ON s.id = r.statement_id"
                        + " WHERE r.merchant_id = ? AND r.status = 1 AND r.settle_exclude = 1"
                        + " AND s.status IN (?, ?)"
                        + " AND NOT EXISTS (SELECT 1 FROM t_settle_item i WHERE i.item_type = 2"
                        + "   AND i.verify_record_id = r.id)"
                        + " ORDER BY r.verify_time, r.id",
                SettleRecordLookup::mapExcluded, merchantId,
                SettleConsts.STATUS_CONFIRMED, SettleConsts.STATUS_PAID);
    }

    /** 某商户在某月已撤销的核销笔数（结算单详情里单列，不计入结算）。 */
    public int cancelledCount(long merchantId, LocalDate from, LocalDate to) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM t_verify_record"
                        + " WHERE merchant_id = ? AND status = 2 AND verify_date BETWEEN ? AND ?",
                Integer.class, merchantId, from, to);
        return count == null ? 0 : count;
    }

    /** 某结算单今天是否已经发过确认提醒（按「结算单 + 提醒日」去重）。 */
    public boolean remindedToday(long statementId, LocalDate today) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log"
                        + " WHERE biz_type = ? AND biz_id = ? AND scene = ? AND create_time >= ? AND create_time < ?",
                Integer.class, SettleConsts.TARGET_STATEMENT, String.valueOf(statementId),
                SettleConsts.SCENE_REMIND, today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        return count != null && count > 0;
    }

    private static ExcludedRecord mapExcluded(ResultSet rs, int i) throws SQLException {
        return new ExcludedRecord(rs.getLong("id"), rs.getLong("merchant_id"), rs.getLong("card_id"),
                rs.getString("card_no"), rs.getString("holder_mask"),
                rs.getObject("verify_time", LocalDateTime.class), rs.getInt("verify_type"),
                rs.getBigDecimal("settle_price"), rs.getLong("account_id"), rs.getString("exclude_reason"));
    }
}
