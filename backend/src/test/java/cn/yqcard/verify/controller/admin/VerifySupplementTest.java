package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.VerifyRecordSpi;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 后台补录 #78（文档 4.5.2、4.4 B8；9.3 用例 #13、#36）：走与扫码相同的校验、verify_type=3、
 * 时间窗口、跨月补录归补录当月、审计。
 */
class VerifySupplementTest extends VerifyTestBase {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd");

    @Autowired
    private VerifyRecordSpi verifyRecordSpi;

    /** 建卡：起算日 = 到期日 − 365 天，返回 [cardId, cardNo]。 */
    private Object[] cardExpiring(LocalDate expire) {
        long holderId = insertHolder("mock_supp_" + System.nanoTime());
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1, expire.minusDays(364), expire);
        return new Object[]{cardId, cardNo};
    }

    private static Map<String, Object> body(String cardNo, long merchantId, LocalDateTime verifyTime, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cardNo", cardNo);
        body.put("merchantId", merchantId);
        body.put("verifyTime", verifyTime.format(DATE_TIME));
        body.put("reason", reason);
        body.put("requestId", uuid());
        return body;
    }

    private JsonNode submit(Map<String, Object> body, String token) throws Exception {
        return post("/api/v1/admin/verify-records/supplement", body, token);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM t_verify_record WHERE id = ?", id);
    }

    @Test
    void successWritesSupplementRecordAndAudit() throws Exception {
        Object[] card = cardExpiring(Yq.today().plusDays(100));
        long cardId = (Long) card[0];
        String cardNo = (String) card[1];
        LocalDateTime at = Yq.today().minusDays(1).atTime(10, 20, 30);

        JsonNode data = data(submit(body(cardNo, 1L, at, "断网 · 纸质登记表 #037"), operatorToken()));
        long recordId = data.get("recordId").asLong();
        assertThat(data.get("settleMonth").asText()).isEqualTo(Yq.today().format(MONTH));
        assertThat(data.get("crossMonth").asBoolean()).isFalse();

        Map<String, Object> row = row(recordId);
        assertThat(((Number) row.get("verify_type")).intValue()).isEqualTo(VerifyTypes.TYPE_SUPPLEMENT);
        assertThat(((Number) row.get("account_id")).longValue()).isZero();
        assertThat(row.get("verify_time")).isEqualTo(at);
        assertThat(jdbc.queryForObject("SELECT verify_date FROM t_verify_record WHERE id = ?", LocalDate.class, recordId))
                .isEqualTo(at.toLocalDate());
        assertThat(jdbc.queryForObject("SELECT active_date FROM t_verify_record WHERE id = ?", LocalDate.class, recordId))
                .isEqualTo(at.toLocalDate());
        assertThat(row.get("supplement_reason")).isEqualTo("断网 · 纸质登记表 #037");
        assertThat(row.get("code_slice")).isNull();
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(1);
        assertThat(((BigDecimal) row.get("settle_price")).compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(((Number) row.get("settle_exclude")).intValue()).isZero();
        assertThat(row.get("holder_mask")).isEqualTo("张 *");
        assertThat(row.get("ip")).isEqualTo("127.0.0.1");
        // 卡次数 +1
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isEqualTo(1);
        // 审计：不含完整卡号
        assertThat(VerifyFixtures.auditCount(jdbc, "supplement", recordId)).isEqualTo(1);
        String after = jdbc.queryForObject("SELECT after_json FROM t_audit_log WHERE action = 'supplement' AND target_id = ?",
                String.class, String.valueOf(recordId));
        assertThat(after).contains(cardNo.substring(8)).contains("crossMonth").doesNotContain(cardNo).doesNotContain("settlePrice");
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Price");
    }

    @Test
    void timeWindowIsYesterdayToMaxDaysAgo() throws Exception {
        int maxDays = paramService.getInt("verify.supplement_max_days");
        String token = operatorToken();
        LocalDate today = Yq.today();

        JsonNode res = submit(body((String) cardExpiring(today.plusDays(100))[1], 1L, today.atTime(9, 0), "今天"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("实际核销时间不得晚于昨天");

        res = submit(body((String) cardExpiring(today.plusDays(100))[1], 1L, today.plusDays(1).atTime(9, 0), "明天"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("实际核销时间不得晚于昨天");

        res = submit(body((String) cardExpiring(today.plusDays(100))[1], 1L, today.minusDays(maxDays + 1).atTime(9, 0), "太早"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("最早只能补录 " + maxDays + " 天前的记录");

        // 30 天前（边界）→ 成功
        Object[] edge = cardExpiring(today.plusDays(100));
        JsonNode ok = submit(body((String) edge[1], 1L, today.minusDays(maxDays).atTime(23, 59, 59), "边界"), token);
        assertThat(code(ok)).as("响应：%s", ok).isZero();
        assertThat(jdbc.queryForObject("SELECT verify_date FROM t_verify_record WHERE id = ?", LocalDate.class,
                data(ok).get("recordId").asLong())).isEqualTo(today.minusDays(maxDays));
    }

    @Test
    void merchantMustExistAndBeEnabled() throws Exception {
        String token = operatorToken();
        String cardNo = (String) cardExpiring(Yq.today().plusDays(100))[1];
        LocalDateTime at = Yq.today().minusDays(1).atTime(9, 0);
        JsonNode res = submit(body(cardNo, 999L, at, "x"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("景区不存在或已停用");
        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 2");
        res = submit(body(cardNo, 2L, at, "x"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(verifyRecordMapper.selectCount(null)).isZero();
    }

    @Test
    void sameCardSameMerchantSameVerifyDayIsRejected() throws Exception {
        Object[] card = cardExpiring(Yq.today().plusDays(100));
        long cardId = (Long) card[0];
        String cardNo = (String) card[1];
        LocalDateTime at = Yq.today().minusDays(1).atTime(9, 0);
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, at.plusHours(1), 1);

        JsonNode res = submit(body(cardNo, 1L, at, "重复"), operatorToken());
        assertCode(res, ErrorCode.VERIFIED_TODAY);
        assertThat(msg(res)).isEqualTo("今日已在本景区核销过（10:00）");
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
        // 同卡别的景区、或同景区别的日期可以补录
        assertThat(code(submit(body(cardNo, 2L, at, "别的景区"), operatorToken()))).isZero();
        assertThat(code(submit(body(cardNo, 1L, at.minusDays(1), "别的日期"), operatorToken()))).isZero();
    }

    @Test
    void cardValidityIsJudgedAsOfVerifyDate() throws Exception {
        String token = operatorToken();
        LocalDate today = Yq.today();
        // 卡在前天到期：补录前天 → 成功；补录昨天 → 3003
        Object[] expired = cardExpiring(today.minusDays(2));
        JsonNode ok = submit(body((String) expired[1], 1L, today.minusDays(2).atTime(15, 0), "到期当天"), token);
        assertThat(code(ok)).as("响应：%s", ok).isZero();
        JsonNode res = submit(body((String) expired[1], 1L, today.minusDays(1).atTime(15, 0), "到期之后"), token);
        assertCode(res, ErrorCode.CARD_EXPIRED);
        assertThat(msg(res)).isEqualTo("该卡已过有效期（" + today.minusDays(2) + "）");

        // 卡昨天到期：补录昨天 → 成功（到期日当天仍有效）
        Object[] yesterday = cardExpiring(today.minusDays(1));
        assertThat(code(submit(body((String) yesterday[1], 1L, today.minusDays(1).atTime(23, 0), "最后一天"), token)))
                .isZero();
        // 卡今天到期：补录今天不行（时间窗口），补录昨天可以
        Object[] todayCard = cardExpiring(today);
        assertThat(code(submit(body((String) todayCard[1], 1L, today.minusDays(1).atTime(8, 0), "有效"), token))).isZero();
    }

    @Test
    void sameEligibilityChecksAsScan() throws Exception {
        String token = operatorToken();
        LocalDate yesterdayDate = Yq.today().minusDays(1);
        LocalDateTime at = yesterdayDate.atTime(9, 0);

        long holderId = insertHolder("mock_supp_unverified");
        String unverified = uniqueCardNo();
        insertCard(unverified, holderId, 0);
        JsonNode res = submit(body(unverified, 1L, at, "未实名"), token);
        assertCode(res, ErrorCode.CARD_NOT_REALNAME);

        String frozen = uniqueCardNo();
        insertCard(frozen, holderId, 3);
        assertCode(submit(body(frozen, 1L, at, "冻结"), token), ErrorCode.CARD_FROZEN);

        assertCode(submit(body(uniqueCardNo(), 1L, at, "不存在"), token), ErrorCode.CARD_NOT_FOUND);

        // 权益停用 / 补录当天在不可用日期 / 年度限次，都按实际核销日判断
        String ok = (String) cardExpiring(Yq.today().plusDays(100))[1];
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 5");
        assertCode(submit(body(ok, 5L, at, "权益停用"), token), ErrorCode.NO_BENEFIT);
        jdbc.update("UPDATE t_benefit SET exclude_dates = ? WHERE merchant_id = 1",
                "[\"" + yesterdayDate.format(MONTH_DAY) + "\"]");
        res = submit(body(ok, 1L, at, "节假日"), token);
        assertCode(res, ErrorCode.HOLIDAY_EXCLUDED);
        jdbc.update("UPDATE t_benefit SET exclude_dates = NULL, limit_per_year = 1 WHERE merchant_id = 1");
        long okId = cardSpi.findByCardNo(ok).orElseThrow().id();
        VerifyFixtures.insertActiveRecord(jdbc, okId, ok, 1, "娘子关景区", 0, Yq.today().withDayOfYear(1).atTime(9, 0), 1);
        res = submit(body(ok, 1L, at, "年限"), token);
        assertCode(res, ErrorCode.YEAR_LIMIT);
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
    }

    @Test
    void replayIsIdempotent() throws Exception {
        String cardNo = (String) cardExpiring(Yq.today().plusDays(100))[1];
        Map<String, Object> body = body(cardNo, 1L, Yq.today().minusDays(1).atTime(9, 0), "重放");
        String token = operatorToken();
        long first = data(submit(body, token)).get("recordId").asLong();
        assertThat(data(submit(body, token)).get("recordId").asLong()).isEqualTo(first);
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
    }

    @Test
    void isoDateTimeAndValidation() throws Exception {
        String cardNo = (String) cardExpiring(Yq.today().plusDays(100))[1];
        Map<String, Object> iso = new LinkedHashMap<>();
        iso.put("cardNo", cardNo);
        iso.put("merchantId", 1L);
        iso.put("verifyTime", Yq.today().minusDays(1).atTime(9, 0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        iso.put("reason", "ISO 格式");
        iso.put("requestId", uuid());
        assertThat(code(submit(iso, operatorToken()))).isZero();

        Map<String, Object> bad = new LinkedHashMap<>(iso);
        bad.put("requestId", uuid());
        bad.remove("reason");
        JsonNode res = submit(bad, operatorToken());
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("reason");

        bad = new LinkedHashMap<>(iso);
        bad.put("requestId", uuid());
        bad.put("verifyTime", "不是时间");
        assertCode(submit(bad, operatorToken()), ErrorCode.PARAM);

        bad = new LinkedHashMap<>(iso);
        bad.put("requestId", uuid());
        bad.remove("merchantId");
        assertThat(msg(submit(bad, operatorToken()))).contains("merchantId");

        bad = new LinkedHashMap<>(iso);
        bad.put("requestId", uuid());
        bad.put("reason", "r".repeat(101));
        assertThat(msg(submit(bad, operatorToken()))).contains("reason");
    }

    @Test
    void rolesAreEnforced() throws Exception {
        Map<String, Object> body = body((String) cardExpiring(Yq.today().plusDays(100))[1], 1L,
                Yq.today().minusDays(1).atTime(9, 0), "x");
        assertCode(submit(body, financeToken()), ErrorCode.FORBIDDEN);
        assertCode(submit(body, null), ErrorCode.UNAUTHORIZED);
        assertCode(submit(body, userToken("supp")), ErrorCode.UNAUTHORIZED);
        assertCode(submit(body, newTicketToken(1L)), ErrorCode.UNAUTHORIZED);
        assertThat(code(submit(body, superAdminToken()))).isZero();
    }

    @Test
    void crossMonthSupplementGoesToCurrentMonth() throws Exception {
        LocalDate d = Yq.today().minusDays(paramService.getInt("verify.supplement_max_days"));
        boolean crossable = !d.format(MONTH).equals(Yq.today().format(MONTH));
        org.junit.jupiter.api.Assumptions.assumeTrue(crossable, "本月无法构造跨月用例（补录最远天数仍落在本月）");

        Object[] card = cardExpiring(Yq.today().plusDays(100));
        String cardNo = (String) card[1];
        // 上月结算单已出
        jdbc.update("INSERT INTO t_settle_statement (merchant_id, merchant_name, settle_month, confirm_deadline)"
                + " VALUES (1, '娘子关景区', ?, ?)", d.format(MONTH), Yq.today());

        JsonNode data = data(submit(body(cardNo, 1L, d.atTime(10, 0), "断网登记"), operatorToken()));
        assertThat(data.get("crossMonth").asBoolean()).isTrue();
        assertThat(data.get("settleMonth").asText()).isEqualTo(Yq.today().format(MONTH));
        Map<String, Object> row = row(data.get("recordId").asLong());
        assertThat(row.get("supplement_reason")).isEqualTo("断网登记（跨月补录）");
        // 封顶累计仍按实际核销日：verify_date 保留
        assertThat(jdbc.queryForObject("SELECT verify_date FROM t_verify_record WHERE id = ?", LocalDate.class,
                data.get("recordId").asLong())).isEqualTo(d);
        // 可结算：本月出单能看到它（跨月补录归补录当月）
        LocalDate monthStart = Yq.today().withDayOfMonth(1);
        assertThat(verifyRecordSpi.findBillable(1, monthStart, Yq.today().with(java.time.temporal.TemporalAdjusters.lastDayOfMonth())))
                .extracting(r -> r.recordId()).contains(data.get("recordId").asLong());

        // 原因很长时截断到 100 字
        JsonNode again = data(submit(body(cardNo, 2L, d.atTime(11, 0), "长".repeat(99)), operatorToken()));
        assertThat(again.get("crossMonth").asBoolean()).isFalse();
    }

    @Test
    void reasonIsTruncatedWithCrossMonthMark() throws Exception {
        LocalDate d = Yq.today().minusDays(paramService.getInt("verify.supplement_max_days"));
        org.junit.jupiter.api.Assumptions.assumeTrue(!d.format(MONTH).equals(Yq.today().format(MONTH)), "本月无法构造跨月用例");
        String cardNo = (String) cardExpiring(Yq.today().plusDays(100))[1];
        jdbc.update("INSERT INTO t_settle_statement (merchant_id, merchant_name, settle_month, confirm_deadline)"
                + " VALUES (3, '冠山景区', ?, ?)", d.format(MONTH), Yq.today());
        JsonNode data = data(submit(body(cardNo, 3L, d.atTime(10, 0), "长".repeat(99)), operatorToken()));
        String reason = (String) row(data.get("recordId").asLong()).get("supplement_reason");
        assertThat(reason).hasSize(100).startsWith("长".repeat(99));
    }
}
