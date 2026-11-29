package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台核销记录查询 #76（文档 4.4 B8）：运营 / 财务可查；筛选、排序、字段、只给卡号后 4 位。 */
class AdminVerifyRecordTest extends VerifyTestBase {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private record Row(long id, long cardId, String cardNo, LocalDateTime at) {
    }

    private Row row(int cardNoSeq, long merchantId, long accountId, int daysAgo, int hour, int type,
                    int status, int settleExclude) {
        long holderId = insertHolder("mock_admin_rec_" + System.nanoTime() + "_" + cardNoSeq);
        String no = uniqueCardNo().substring(0, 10) + String.format("%02d", cardNoSeq % 100);
        long cardId = insertCard(no, holderId, 1);
        LocalDateTime at = Yq.today().minusDays(daysAgo).atTime(hour, 0);
        long id = VerifyFixtures.insertRecord(jdbc, cardId, no, merchantId, merchantName(merchantId), accountId, at,
                type, status, status == VerifyTypes.RECORD_ACTIVE ? at.toLocalDate() : null, "25.00");
        if (settleExclude == 1) {
            jdbc.update("UPDATE t_verify_record SET settle_exclude = 1, exclude_reason = '重复入园' WHERE id = ?", id);
        }
        jdbc.update("UPDATE t_verify_record SET ip = ? WHERE id = ?", "10.0.0." + (cardNoSeq % 250 + 1), id);
        return new Row(id, cardId, no, at);
    }

    private static String merchantName(long id) {
        return java.util.Map.of(1L, "娘子关景区", 2L, "藏山景区", 3L, "冠山景区").get(id);
    }

    /** 取分页结果里的记录 id（按返回顺序）。 */
    private static List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.get("list").forEach(n -> ids.add(n.get("recordId").asLong()));
        return ids;
    }

    private JsonNode query(String qs, String token) throws Exception {
        return data(get("/api/v1/admin/verify-records" + (qs == null ? "" : qs), token));
    }

    @Test
    void financeAndOperatorCanQueryOthersCannot() throws Exception {
        assertThat(code(get("/api/v1/admin/verify-records", financeToken()))).isZero();
        assertThat(code(get("/api/v1/admin/verify-records", operatorToken()))).isZero();
        assertThat(code(get("/api/v1/admin/verify-records", superAdminToken()))).isZero();
        assertCode(get("/api/v1/admin/verify-records", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/verify-records", newTicketToken(1L)), ErrorCode.UNAUTHORIZED);
        assertThat(query(null, operatorToken()).get("list").size()).isZero();
        assertThat(query(null, operatorToken()).get("total").asLong()).isZero();
    }

    @Test
    void filtersSortsAndExposesFields() throws Exception {
        long acc1 = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
        long acc2 = insertVerifyAccount(uniqueAccount(), 2L, 1, true);
        Row r1 = row(1, 1, acc1, 0, 9, 1, 1, 0);
        Row r2 = row(2, 1, acc1, 1, 10, 2, 1, 0);
        Row r3 = row(3, 2, acc2, 2, 11, 3, 1, 1);
        Row r4 = row(4, 2, acc2, 3, 12, 1, 2, 0);
        String token = operatorToken();

        // 默认按核销时间倒序
        assertThat(ids(query(null, token))).containsExactly(r1.id(), r2.id(), r3.id(), r4.id());

        JsonNode first = query(null, token).get("list").get(0);
        assertThat(first.get("recordId").asLong()).isEqualTo(r1.id());
        assertThat(first.get("verifyTime").asText()).isEqualTo(r1.at().format(DATE_TIME));
        assertThat(first.get("cardNoTail").asText()).isEqualTo(r1.cardNo().substring(8));
        assertThat(first.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(first.get("merchantId").asLong()).isEqualTo(1L);
        assertThat(first.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(first.get("verifyType").asInt()).isEqualTo(1);
        assertThat(first.get("verifyTypeName").asText()).isEqualTo("扫码");
        assertThat(first.get("settlePrice").asText()).isEqualTo("25.00");
        assertThat(first.get("settleExclude").asInt()).isZero();
        assertThat(first.get("status").asInt()).isEqualTo(1);
        assertThat(first.get("statusName").asText()).isEqualTo("有效");
        assertThat(first.get("operatorId").asLong()).isEqualTo(acc1);
        assertThat(first.get("operatorName").asText()).isEqualTo("核销员" + account(acc1));
        assertThat(first.get("settleStatus").asInt()).isZero();
        assertThat(first.has("statementId")).isFalse();
        assertThat(first.has("excludeReason")).isFalse();
        assertThat(first.has("ip")).isTrue();
        assertThat(first.get("ip").asText()).isEqualTo("10.0.0.2");
        // 只给卡号后 4 位
        assertThat(first.has("cardNo")).isFalse();
        assertThat(first.toString()).doesNotContain(r1.cardNo());

        JsonNode excluded = query("?settleExclude=1", token).get("list").get(0);
        assertThat(excluded.get("recordId").asLong()).isEqualTo(r3.id());
        assertThat(excluded.get("excludeReason").asText()).isEqualTo("重复入园");
        assertThat(excluded.get("verifyTypeName").asText()).isEqualTo("后台补录");
        JsonNode cancelled = query("?status=2", token).get("list").get(0);
        assertThat(cancelled.get("statusName").asText()).isEqualTo("已撤销");

        // 筛选
        assertThat(ids(query("?merchantId=1", token))).containsExactly(r1.id(), r2.id());
        assertThat(ids(query("?merchantId=2", token))).containsExactly(r3.id(), r4.id());
        assertThat(ids(query("?verifyType=3", token))).containsExactly(r3.id());
        assertThat(ids(query("?accountId=" + acc2, token))).containsExactly(r3.id(), r4.id());
        assertThat(ids(query("?settleExclude=0", token))).containsExactly(r1.id(), r2.id(), r4.id());
        assertThat(ids(query("?status=1", token))).containsExactly(r1.id(), r2.id(), r3.id());
        assertThat(ids(query("?cardNoTail=" + r2.cardNo().substring(8), token))).containsExactly(r2.id());
        assertThat(query("?cardNoTail=0000", token).get("list").size()).isZero();
        assertThat(ids(query("?merchantId=1&verifyType=2&status=1", token))).containsExactly(r2.id());

        // 分页
        JsonNode page = query("?pageSize=3&pageNo=2", token);
        assertThat(page.get("list").size()).isEqualTo(1);
        assertThat(page.get("total").asLong()).isEqualTo(4L);
        assertThat(page.get("pageNo").asLong()).isEqualTo(2L);
    }

    @Test
    void timeRangeAcceptsTwoFormatsAndDates() throws Exception {
        long acc = insertVerifyAccount(uniqueAccount(), 1L, 1, true);
        Row today = row(1, 1, acc, 0, 9, 1, 1, 0);
        Row yesterday = row(2, 1, acc, 1, 9, 1, 1, 0);
        String token = operatorToken();
        LocalDateTime start = Yq.today().minusDays(1).atTime(8, 30);
        LocalDateTime end = Yq.today().atTime(10, 0);

        assertThat(ids(query("?startTime=" + start.format(DATE_TIME) + "&endTime=" + end.format(DATE_TIME), token)))
                .containsExactly(today.id(), yesterday.id());
        assertThat(ids(query("?startTime=" + start.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                + "&endTime=" + end.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME), token)))
                .containsExactly(today.id(), yesterday.id());
        // 纯日期：开始取 00:00:00，结束取 23:59:59
        assertThat(ids(query("?startTime=" + Yq.today().minusDays(1) + "&endTime=" + Yq.today(), token)))
                .containsExactly(today.id(), yesterday.id());
        assertThat(ids(query("?startTime=" + Yq.today(), token))).containsExactly(today.id());
        assertThat(query("?endTime=" + Yq.today().minusDays(2), token).get("list").size()).isZero();

        JsonNode bad = get("/api/v1/admin/verify-records?startTime=yesterday", operatorToken());
        assertCode(bad, ErrorCode.PARAM);
        assertThat(msg(bad)).contains("时间格式");
        assertCode(get("/api/v1/admin/verify-records?endTime=2026/11/01", operatorToken()), ErrorCode.PARAM);
    }

    private String account(long accountId) {
        return jdbc.queryForObject("SELECT account FROM t_verify_account WHERE id = ?", String.class, accountId);
    }
}
