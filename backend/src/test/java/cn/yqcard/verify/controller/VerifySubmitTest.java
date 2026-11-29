package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 提交核销 #27：扫码 / 手输、单价快照、不返回金额、幂等、同卡同景区同日唯一、各错误码、通知与告警。
 * 文档 9.3 用例 #3（串行版）、#4、#12、#22、#29、#32、#37（核销部分）、#40（核销接口部分）。
 */
class VerifySubmitTest extends VerifyTestBase {
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd");

    /** 建持卡人 + 有效卡，返回 [cardId, cardNo]。 */
    private Object[] newValidCard(String tag) {
        long holderId = insertHolder("mock_submit_" + tag);
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        return new Object[]{cardId, cardNo};
    }

    private static Map<String, Object> scanBody(String cardNo, String code, String requestId) {
        Map<String, Object> body = manualBody(cardNo, requestId);
        body.put("dynamicCode", code);
        body.put("verifyType", 1);
        return body;
    }

    private static Map<String, Object> manualBody(String cardNo, String requestId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cardNo", cardNo);
        body.put("requestId", requestId);
        body.put("verifyType", 2);
        return body;
    }

    private Map<String, Object> recordRow(long recordId) {
        return jdbc.queryForMap("SELECT * FROM t_verify_record WHERE id = ?", recordId);
    }

    @Test
    void scanSuccessWritesRecordSnapshotAndIncrementsCard() throws Exception {
        Object[] card = newValidCard("scan");
        long cardId = (Long) card[0];
        String cardNo = (String) card[1];
        String requestId = uuid();
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
        String token = verifyToken(accountId, 1L, 1);

        JsonNode data = data(post("/api/v1/verify", scanBody(cardNo, dynamicCode(cardNo, 0), requestId), token));
        long recordId = data.get("recordId").asLong();
        assertThat(data.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(data.get("holderName").asText()).isEqualTo("张 *");
        assertThat(data.get("cardNoTail").asText()).isEqualTo(cardNo.substring(8));
        assertThat(data.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(data.get("verifyTime").asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
        assertThat(data.get("verifyCount").asInt()).isEqualTo(1);
        assertThat(data.get("verifyType").asInt()).isEqualTo(1);
        assertThat(data.get("status").asInt()).isEqualTo(1);
        // 用例 #40：核销接口返回不含任何金额
        assertThat(data.toString()).doesNotContain("Price").doesNotContain("price").doesNotContain("amount")
                .doesNotContain("Amount").doesNotContain("25.00");

        Map<String, Object> row = recordRow(recordId);
        assertThat(((Number) row.get("card_id")).longValue()).isEqualTo(cardId);
        assertThat(row.get("card_no")).isEqualTo(cardNo);
        assertThat(row.get("holder_mask")).isEqualTo("张 *");
        assertThat(((Number) row.get("merchant_id")).longValue()).isEqualTo(1L);
        assertThat(row.get("merchant_name")).isEqualTo("娘子关景区");
        assertThat(((Number) row.get("account_id")).longValue()).isEqualTo(accountId);
        assertThat(((Number) row.get("verify_type")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("settle_exclude")).intValue()).isZero();
        assertThat(((Number) row.get("settle_status")).intValue()).isZero();
        assertThat(row.get("code_slice")).isNotNull();
        assertThat(row.get("request_id")).isEqualTo(requestId);
        assertThat(jdbc.queryForObject("SELECT verify_date FROM t_verify_record WHERE id = ?", LocalDate.class, recordId))
                .isEqualTo(Yq.today());
        assertThat(jdbc.queryForObject("SELECT active_date FROM t_verify_record WHERE id = ?", LocalDate.class, recordId))
                .isEqualTo(Yq.today());
        // 单价快照：原样抄录，不做加减
        assertThat(((BigDecimal) row.get("settle_price")).compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(row.get("supplement_reason")).isNull();
        assertThat(row.get("cap_flag")).isNull();

        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_verify_time FROM t_card WHERE id = ?", LocalDateTime.class, cardId))
                .isNotNull();
    }

    @Test
    void manualSuccessWithoutCode() throws Exception {
        Object[] card = newValidCard("manual");
        String cardNo = (String) card[1];
        String token = newTicketToken(1L);

        JsonNode data = data(post("/api/v1/verify", manualBody(cardNo, uuid()), token));
        // 用例 #12：手输核销 verify_type=2，code_slice 为空
        Map<String, Object> row = recordRow(data.get("recordId").asLong());
        assertThat(((Number) row.get("verify_type")).intValue()).isEqualTo(2);
        assertThat(row.get("code_slice")).isNull();
        assertThat(data.get("verifyType").asInt()).isEqualTo(2);

        // 当日再次手输或扫码都被拦截
        JsonNode again = post("/api/v1/verify", scanBody(cardNo, dynamicCode(cardNo, 0), uuid()), token);
        assertCode(again, ErrorCode.VERIFIED_TODAY);
        assertThat(msg(again)).matches("今日已在本景区核销过（\\d{2}:\\d{2}）");
    }

    @Test
    void sameCardSameMerchantSameDayIsRejected() throws Exception {
        Object[] card = newValidCard("dup");
        long cardId = (Long) card[0];
        String cardNo = (String) card[1];
        String token = newTicketToken(1L);
        post("/api/v1/verify", manualBody(cardNo, uuid()), token);

        // 用例 #3 的串行版：第二次 → 3007，msg 含（HH:mm）
        JsonNode second = post("/api/v1/verify", manualBody(cardNo, uuid()), token);
        assertCode(second, ErrorCode.VERIFIED_TODAY);
        assertThat(msg(second)).contains("（").contains(":");
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isEqualTo(1);

        // 模拟并发后到者：库里已有今天有效记录再提交 → 3007，不再插记录、卡次数不变
        String other = (String) newValidCard("dup2")[1];
        long otherId = cardSpi.findByCardNo(other).orElseThrow().id();
        VerifyFixtures.insertActiveRecord(jdbc, otherId, other, 1, "娘子关景区", 0, Yq.today().atTime(9, 5, 0), 1);
        JsonNode late = post("/api/v1/verify", manualBody(other, uuid()), token);
        assertCode(late, ErrorCode.VERIFIED_TODAY);
        assertThat(msg(late)).isEqualTo("今日已在本景区核销过（09:05）");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_verify_record WHERE card_id = ?", Integer.class, otherId))
                .isEqualTo(1);
        assertThat(cardSpi.findById(otherId).orElseThrow().verifyCount()).isZero();

        // 别的景区当天可以核销
        assertThat(code(post("/api/v1/verify", manualBody(other, uuid()), newTicketToken(2L)))).isZero();
    }

    @Test
    void replayWithSameRequestIdReturnsFirstResult() throws Exception {
        Object[] card = newValidCard("replay");
        String cardNo = (String) card[1];
        String token = newTicketToken(1L);
        String requestId = uuid();

        JsonNode first = data(post("/api/v1/verify", manualBody(cardNo, requestId), token));
        // 用例 #32：网络重试提交两次只产生一条记录
        JsonNode replay = data(post("/api/v1/verify", manualBody(cardNo, requestId), token));
        assertThat(replay.get("recordId").asLong()).isEqualTo(first.get("recordId").asLong());
        assertThat(replay.get("verifyCount").asInt()).isEqualTo(1);
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
        assertThat(cardSpi.findById((Long) card[0]).orElseThrow().verifyCount()).isEqualTo(1);

        // 扫码重放同样幂等
        JsonNode scanned = data(post("/api/v1/verify", scanBody(cardNo, dynamicCode(cardNo, 0), requestId), token));
        assertThat(scanned.get("recordId").asLong()).isEqualTo(first.get("recordId").asLong());
    }

    @Test
    void priceIsSnapshottedAtVerifyTime() throws Exception {
        // 用例 #37：合同单价变更只对之后的核销生效
        String first = (String) newValidCard("price")[1];
        String token = newTicketToken(1L);
        long oldRecord = data(post("/api/v1/verify", manualBody(first, uuid()), token)).get("recordId").asLong();

        jdbc.update("UPDATE t_benefit SET settle_price = 22.00 WHERE merchant_id = 1");
        String second = (String) newValidCard("price2")[1];
        long newRecord = data(post("/api/v1/verify", manualBody(second, uuid()), token)).get("recordId").asLong();

        assertThat(((BigDecimal) recordRow(newRecord).get("settle_price")).compareTo(new BigDecimal("22.00"))).isZero();
        assertThat(((BigDecimal) recordRow(oldRecord).get("settle_price")).compareTo(new BigDecimal("25.00"))).isZero();
    }

    @Test
    void capAmountNeverBlocksVerification() throws Exception {
        // 用例 #22：累计核销金额已超 33.30 元，核销照常成功
        Object[] card = newValidCard("cap");
        long cardId = (Long) card[0];
        String cardNo = (String) card[1];
        for (int i = 1; i <= 5; i++) {
            VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0,
                    Yq.today().minusDays(i).atTime(10, 0), 1);
        }
        JsonNode data = data(post("/api/v1/verify", manualBody(cardNo, uuid()), newTicketToken(1L)));
        assertThat(data.get("recordId").asLong()).isPositive();
        assertThat(recordRow(data.get("recordId").asLong()).get("cap_flag")).isNull();
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Amount");
    }

    @Test
    void merchantIsTakenFromJwtNotFromBody() throws Exception {
        // 用例 #29：伪造 merchant_id / account_id 参数无效（以 JWT 为准）
        String cardNo = (String) newValidCard("jwt")[1];
        Map<String, Object> body = manualBody(cardNo, uuid());
        body.put("merchantId", 6);
        body.put("accountId", 999);
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
        JsonNode data = data(post("/api/v1/verify", body, verifyToken(accountId, 1L, 1)));
        assertThat(data.get("merchantName").asText()).isEqualTo("娘子关景区");
        Map<String, Object> row = recordRow(data.get("recordId").asLong());
        assertThat(((Number) row.get("merchant_id")).longValue()).isEqualTo(1L);
        assertThat(((Number) row.get("account_id")).longValue()).isEqualTo(accountId);
        assertThat(row.get("ip")).isNotNull();
    }

    @Test
    void errorCodesAreReturnedThroughSubmit() throws Exception {
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
        String token = verifyToken(accountId, 1L, 1);

        assertCode(post("/api/v1/verify", manualBody(uniqueCardNo(), uuid()), token), ErrorCode.CARD_NOT_FOUND);

        long holderId = insertHolder("mock_submit_err");
        String expired = uniqueCardNo();
        insertCard(expired, holderId, 1, Yq.today().minusDays(10), Yq.today().minusDays(1));
        JsonNode res = post("/api/v1/verify", manualBody(expired, uuid()), token);
        assertCode(res, ErrorCode.CARD_EXPIRED);
        assertThat(msg(res)).isEqualTo("该卡已过有效期（" + Yq.today().minusDays(1) + "）");

        String unverified = uniqueCardNo();
        insertCard(unverified, holderId, 0);
        assertCode(post("/api/v1/verify", manualBody(unverified, uuid()), token), ErrorCode.CARD_NOT_REALNAME);

        String frozen = uniqueCardNo();
        insertCard(frozen, holderId, 3);
        assertCode(post("/api/v1/verify", manualBody(frozen, uuid()), token), ErrorCode.CARD_FROZEN);

        String ok = uniqueCardNo();
        long okId = insertCard(ok, holderId, 1);
        assertCode(post("/api/v1/verify", scanBody(ok, "ABCDEFG23456", uuid()), token), ErrorCode.CODE_INVALID);
        assertCode(post("/api/v1/verify", scanBody(ok, dynamicCode(ok, -10), uuid()), token), ErrorCode.CODE_EXPIRED);

        // 3009：景区 5 权益停用
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 5");
        assertCode(post("/api/v1/verify", manualBody(ok, uuid()), newTicketToken(5L)), ErrorCode.NO_BENEFIT);
        // 3010：景区 2 今天不可用
        jdbc.update("UPDATE t_benefit SET exclude_dates = ? WHERE merchant_id = 2",
                "[\"" + Yq.today().format(MONTH_DAY) + "\"]");
        res = post("/api/v1/verify", manualBody(ok, uuid()), newTicketToken(2L));
        assertCode(res, ErrorCode.HOLIDAY_EXCLUDED);
        assertThat(msg(res)).isEqualTo("该卡在法定节假日不可用");
        // 3008：景区 3 年度限 1 次，今年已核销 1 次
        jdbc.update("UPDATE t_benefit SET limit_per_year = 1 WHERE merchant_id = 3");
        VerifyFixtures.insertActiveRecord(jdbc, okId, ok, 3, "冠山景区", 0, Yq.today().withDayOfYear(1).atTime(10, 0), 1);
        res = post("/api/v1/verify", manualBody(ok, uuid()), newTicketToken(3L));
        assertCode(res, ErrorCode.YEAR_LIMIT);
        assertThat(msg(res)).isEqualTo("该卡本年次数已用完（1/1）");

        // 只有造数那一条，核销一条都没写进去
        assertThat(verifyRecordMapper.selectCount(null)).isEqualTo(1L);
        assertThat(cardSpi.findById(okId).orElseThrow().verifyCount()).isZero();
    }

    @Test
    void paramValidation() throws Exception {
        String token = newTicketToken(1L);
        String cardNo = uniqueCardNo();
        Map<String, Object> noCard = new LinkedHashMap<>();
        noCard.put("requestId", uuid());
        noCard.put("verifyType", 2);
        JsonNode res = post("/api/v1/verify", noCard, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("cardNo");

        Map<String, Object> noRequest = new LinkedHashMap<>();
        noRequest.put("cardNo", cardNo);
        noRequest.put("verifyType", 2);
        res = post("/api/v1/verify", noRequest, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("requestId");

        Map<String, Object> supplement = manualBody(cardNo, uuid());
        supplement.put("verifyType", 3);
        assertThat(msg(post("/api/v1/verify", supplement, token))).isEqualTo("后台补录请走补录接口");

        Map<String, Object> noCode = manualBody(cardNo, uuid());
        noCode.put("verifyType", 1);
        assertThat(msg(post("/api/v1/verify", noCode, token))).contains("动态码");

        Map<String, Object> badType = manualBody(cardNo, uuid());
        badType.put("verifyType", 9);
        assertThat(msg(post("/api/v1/verify", badType, token))).contains("verifyType");

        Map<String, Object> noType = manualBody(cardNo, uuid());
        noType.remove("verifyType");
        assertThat(msg(post("/api/v1/verify", noType, token))).contains("verifyType");

        Map<String, Object> longRequest = manualBody(cardNo, "r".repeat(65));
        assertThat(msg(post("/api/v1/verify", longRequest, token))).contains("requestId");
    }

    @Test
    void requiresVerifyToken() throws Exception {
        String cardNo = (String) newValidCard("token")[1];
        assertCode(post("/api/v1/verify", manualBody(cardNo, uuid()), null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/verify", manualBody(cardNo, uuid()), userToken("submit")), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/verify", manualBody(cardNo, uuid()), operatorToken()), ErrorCode.UNAUTHORIZED);
        // 景区管理员也可以核销
        assertThat(code(post("/api/v1/verify", manualBody(cardNo, uuid()), newManagerToken(1L)))).isZero();
    }

    @Test
    void subscribeMessageIsSentAfterCommit() throws Exception {
        String openid = "mock_submit_notify_" + System.nanoTime();
        String cardNo = uniqueCardNo();
        long[] ids = new long[3];
        long recordId = inNewTransaction(() -> {
            ids[0] = insertHolder(openid);
            ids[1] = insertCard(cardNo, ids[0], 1);
            ids[2] = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
            JsonNode res = post("/api/v1/verify", manualBody(cardNo, uuid()), verifyToken(ids[2], 1L, 1));
            assertThat(code(res)).as("提交核销应成功：%s", res).isZero();
            return data(res).get("recordId").asLong();
        });
        try {
            List<String> rows = awaitRows("SELECT CONCAT(receiver, '|', content) FROM t_notify_log"
                    + " WHERE channel = 'subscribe' AND scene = 'verify_success'"
                    + " AND biz_type = 'verify_record' AND biz_id = ?", String.valueOf(recordId));
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0)).startsWith(openid + "|");
            assertThat(rows.get(0)).contains("merchantName=娘子关景区").contains("verifyCount=1").contains("verifyTime=");
        } finally {
            inNewTransaction(VerifyFixtures.asCallable(() -> {
                jdbc.update("DELETE FROM t_notify_log WHERE biz_type = 'verify_record' AND biz_id = ?", String.valueOf(recordId));
                jdbc.update("DELETE FROM t_verify_record WHERE id = ?", recordId);
                jdbc.update("DELETE FROM t_card WHERE id = ?", ids[1]);
                jdbc.update("DELETE FROM t_card_holder WHERE id = ?", ids[0]);
                jdbc.update("DELETE FROM t_verify_account WHERE id = ?", ids[2]);
            }));
        }
    }

    @Test
    void burstAlertWhenAccountExceedsPerMinuteThreshold() throws Exception {
        String openid = "mock_submit_burst_" + System.nanoTime();
        String cardNo = uniqueCardNo();
        int threshold = paramService.getInt("verify.alert_per_minute");
        long[] ids = new long[3];
        long recordId = inNewTransaction(() -> {
            ids[0] = insertHolder(openid);
            ids[1] = insertCard(cardNo, ids[0], 1);
            ids[2] = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
            // 该账号最近 1 分钟内已有 threshold 笔有效核销（一卡一笔，都是今天的记录）
            for (int i = 1; i <= threshold; i++) {
                long otherCard = insertCard(uniqueCardNo(), ids[0], 1);
                VerifyFixtures.insertActiveRecord(jdbc, otherCard, cardSpi.findById(otherCard).orElseThrow().cardNo(),
                        1, "娘子关景区", ids[2], Yq.now().minusSeconds(30 - i), 2);
            }
            JsonNode res = post("/api/v1/verify", manualBody(cardNo, uuid()), verifyToken(ids[2], 1L, 1));
            assertThat(code(res)).as("提交核销应成功：%s", res).isZero();
            return data(res).get("recordId").asLong();
        });
        try {
            List<String> rows = awaitRows("SELECT content FROM t_notify_log WHERE channel = 'alert'"
                    + " AND scene = 'verify_burst' AND content LIKE ?", "%1 分钟内核销 " + (threshold + 1) + " 笔");
            assertThat(rows).hasSize(1);
        } finally {
            inNewTransaction(VerifyFixtures.asCallable(() -> {
                jdbc.update("DELETE FROM t_notify_log WHERE (biz_type = 'verify_record' AND biz_id = ?)"
                        + " OR (channel = 'alert' AND scene = 'verify_burst')", String.valueOf(recordId));
                jdbc.update("DELETE FROM t_verify_record WHERE account_id = ?", ids[2]);
                jdbc.update("DELETE FROM t_card WHERE holder_id = ?", ids[0]);
                jdbc.update("DELETE FROM t_card_holder WHERE id = ?", ids[0]);
                jdbc.update("DELETE FROM t_verify_account WHERE id = ?", ids[2]);
            }));
        }
    }

    /** 轮询等待异步通知落库（最多 5 秒）。 */
    private List<String> awaitRows(String sql, Object... args) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            List<String> rows = jdbc.queryForList(sql, String.class, args);
            if (!rows.isEmpty()) {
                return rows;
            }
            Thread.sleep(100);
        }
        return List.of();
    }
}
