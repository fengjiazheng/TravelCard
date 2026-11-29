package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 持卡人核销记录 #15（文档 4.1 U9）：本人卡、按时间倒序分页、summary（有效数 / 去重景区 / 本年剩余）、不含金额。 */
class CardRecordTest extends VerifyTestBase {

    private record Own(long cardId, String cardNo, String token) {
    }

    private Own ownCard(String tag) throws Exception {
        long holderId = insertHolder(VerifyFixtures.userOpenid(tag));
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        return new Own(cardId, cardNo, userToken(tag));
    }

    private void record(Own own, long merchantId, String merchantName, int daysAgo, int type, int status) {
        java.time.LocalDateTime at = Yq.today().minusDays(daysAgo).atTime(10, 0);
        long id = VerifyFixtures.insertRecord(jdbc, own.cardId(), own.cardNo(), merchantId, merchantName, 0, at, type,
                status, status == VerifyTypes.RECORD_ACTIVE ? at.toLocalDate() : null, "25.00");
        if (status == VerifyTypes.RECORD_CANCELLED) {
            jdbc.update("UPDATE t_verify_record SET cancel_time = ?, cancel_reason = '误扫' WHERE id = ?", at.plusMinutes(2), id);
        }
    }

    private static List<String> merchants(JsonNode list) {
        List<String> names = new ArrayList<>();
        list.forEach(n -> names.add(n.get("merchantName").asText()));
        return names;
    }

    @Test
    void listsOwnRecordsDescendingWithSummary() throws Exception {
        Own own = ownCard("records_ok");
        record(own, 1, "娘子关景区", 5, 1, VerifyTypes.RECORD_ACTIVE);
        record(own, 2, "藏山景区", 2, 2, VerifyTypes.RECORD_ACTIVE);
        record(own, 3, "冠山景区", 3, 3, VerifyTypes.RECORD_CANCELLED);
        // 别人的记录不出现
        Own other = ownCard("records_other");
        record(other, 1, "娘子关景区", 1, 1, VerifyTypes.RECORD_ACTIVE);

        JsonNode data = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token()));
        assertThat(data.get("total").asLong()).isEqualTo(3L);
        assertThat(data.get("pageNo").asLong()).isEqualTo(1L);
        assertThat(data.get("pageSize").asLong()).isEqualTo(20L);
        assertThat(merchants(data.get("list"))).containsExactly("藏山景区", "冠山景区", "娘子关景区");

        JsonNode first = data.get("list").get(0);
        assertThat(first.get("verifyTime").asText()).isEqualTo(Yq.today().minusDays(2).atTime(10, 0)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        assertThat(first.get("verifyType").asInt()).isEqualTo(2);
        assertThat(first.get("verifyTypeName").asText()).isEqualTo("手输卡号");
        assertThat(first.get("status").asInt()).isEqualTo(1);
        assertThat(first.get("statusName").asText()).isEqualTo("有效");
        assertThat(first.has("cancelTime")).isFalse();
        JsonNode cancelled = data.get("list").get(1);
        assertThat(cancelled.get("verifyTypeName").asText()).isEqualTo("后台补录");
        assertThat(cancelled.get("statusName").asText()).isEqualTo("已撤销");
        assertThat(cancelled.has("cancelTime")).isTrue();
        assertThat(first.toString()).doesNotContain("amount").doesNotContain("Price").doesNotContain("settlePrice");
        assertThat(first.has("cardNo")).isFalse();

        JsonNode summary = data.get("summary");
        assertThat(summary.get("totalCount").asLong()).isEqualTo(2L);
        assertThat(summary.get("merchantCount").asLong()).isEqualTo(2L);
        // 没有任何景区设年度限次 → null（不输出）
        assertThat(summary.has("remainThisYear")).isFalse();
    }

    @Test
    void remainThisYearIsMinimumOverLimitedMerchants() throws Exception {
        Own own = ownCard("records_year");
        record(own, 1, "娘子关景区", 5, 1, VerifyTypes.RECORD_ACTIVE);
        record(own, 2, "藏山景区", 5, 1, VerifyTypes.RECORD_ACTIVE);
        record(own, 1, "娘子关景区", 40, 1, VerifyTypes.RECORD_ACTIVE);

        jdbc.update("UPDATE t_benefit SET limit_per_year = 2 WHERE merchant_id = 1");
        JsonNode summary = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token())).get("summary");
        // 娘子关限 2 次、今年已用 2 次 → 0；藏山不限 → 不参与
        assertThat(summary.get("remainThisYear").asInt()).isZero();

        jdbc.update("UPDATE t_benefit SET limit_per_year = 5 WHERE merchant_id = 2");
        summary = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token())).get("summary");
        // 藏山限 5 次、已用 1 次 → 4；取各有限次景区的最小值
        assertThat(summary.get("remainThisYear").asInt()).isZero();

        jdbc.update("UPDATE t_benefit SET limit_per_year = 10 WHERE merchant_id = 1");
        summary = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token())).get("summary");
        assertThat(summary.get("remainThisYear").asInt()).isEqualTo(4);

        // 停用的权益不参与
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 2");
        summary = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token())).get("summary");
        assertThat(summary.get("remainThisYear").asInt()).isEqualTo(8);
    }

    @Test
    void paging() throws Exception {
        Own own = ownCard("records_page");
        for (int i = 0; i < 3; i++) {
            record(own, 1, "娘子关景区", i, 1, VerifyTypes.RECORD_ACTIVE);
        }
        JsonNode page1 = data(get("/api/v1/cards/" + own.cardId() + "/records?pageSize=1&pageNo=1", own.token()));
        assertThat(page1.get("list").size()).isEqualTo(1);
        assertThat(page1.get("total").asLong()).isEqualTo(3L);
        assertThat(page1.get("pageSize").asLong()).isEqualTo(1L);
        assertThat(page1.get("summary").get("totalCount").asLong()).isEqualTo(3L);
        // 倒序：第 3 页是 3 条里最早的那条（2 天前）
        JsonNode page3 = data(get("/api/v1/cards/" + own.cardId() + "/records?pageSize=1&pageNo=3", own.token()));
        assertThat(page3.get("list").size()).isEqualTo(1);
        assertThat(page3.get("list").get(0).get("verifyTime").asText())
                .isEqualTo(Yq.today().minusDays(2).atTime(10, 0).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        assertThat(data(get("/api/v1/cards/" + own.cardId() + "/records?pageSize=1&pageNo=4", own.token()))
                .get("list").size()).isZero();
    }

    @Test
    void ownershipAndToken() throws Exception {
        Own own = ownCard("records_token");
        assertCode(get("/api/v1/cards/" + own.cardId() + "/records", userToken("records_nobody")), ErrorCode.FORBIDDEN);
        assertCode(get("/api/v1/cards/999999/records", userToken("records_nobody")), ErrorCode.CARD_NOT_FOUND);
        assertCode(get("/api/v1/cards/" + own.cardId() + "/records", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/cards/" + own.cardId() + "/records", newTicketToken(1L)), ErrorCode.UNAUTHORIZED);
        // 空记录
        JsonNode empty = data(get("/api/v1/cards/" + own.cardId() + "/records", own.token()));
        assertThat(empty.get("list").size()).isZero();
        assertThat(empty.get("summary").get("totalCount").asLong()).isZero();
        assertThat(empty.get("summary").get("merchantCount").asLong()).isZero();
    }
}
