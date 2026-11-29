package cn.yqcard.settle;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 结算出单与预览（文档 5.9.3 / 5.9.4，接口 #79 / #80；必测用例 #22、#36）。
 * 出单月份一律用 {@link Yq#today()} 动态算的上月。
 */
class SettleGenerateTest extends SettleTestSupport {

    /** 上月：娘子关 3 笔（含 1 笔后台补录）+ 1 笔已撤销；藏山 2 笔。每笔一张卡，避免触发封顶。 */
    @Test
    void generateCreatesDraftPerMerchantAndAttachesRecords() throws Exception {
        String month = lastMonthStr();
        long cardA = seedCard();
        long cardB = seedCard();
        long cardC = seedCard();
        long cardD = seedCard();
        long cardE = seedCard();
        long r1 = seedVerifyRecord(cardA, M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        long r2 = seedVerifyRecord(cardB, M_NIANGZIGUAN, lastMonthDay(6, 9), "25.00", 3, 0L);
        long r3 = seedVerifyRecord(cardC, M_NIANGZIGUAN, lastMonthDay(7, 9), "25.00");
        long cancelled = seedVerifyRecord(cardD, M_NIANGZIGUAN, lastMonthDay(8, 9), "25.00");
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);
        long r4 = seedVerifyRecord(cardD, M_CANGSHAN, lastMonthDay(9, 10), "25.00");
        long r5 = seedVerifyRecord(cardE, M_CANGSHAN, lastMonthDay(10, 10), "25.00");

        JsonNode data = data(post("/api/v1/admin/settle/generate",
                Map.of("month", month, "requestId", "req-gen-1"), adminLogin("fin01")));

        assertThat(data.get("generated").asInt()).isEqualTo(2);
        assertThat(data.get("month").asText()).isEqualTo(month);

        Map<String, Object> st1 = statementRow(statementOf(M_NIANGZIGUAN, month));
        assertThat(st1.get("status")).isEqualTo(0);
        assertThat(st1.get("version")).isEqualTo(1);
        assertThat(st1.get("verify_count")).isEqualTo(3);
        assertThat(((BigDecimal) st1.get("unit_price")).compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(((BigDecimal) st1.get("count_amount")).compareTo(new BigDecimal("75.00"))).isZero();
        assertThat(((BigDecimal) st1.get("cap_deduction")).compareTo(BigDecimal.ZERO)).isZero();
        assertThat(((BigDecimal) st1.get("payable_amount")).compareTo(new BigDecimal("75.00"))).isZero();
        assertThat(((java.sql.Date) st1.get("confirm_deadline")).toLocalDate())
                .isEqualTo(YearMonth.from(Yq.today()).atDay(10));
        assertThat(st1.get("review_rounds")).isEqualTo(0);
        assertThat(st1.get("merchant_name")).isEqualTo(M_NIANGZIGUAN_NAME);

        Map<String, Object> st2 = statementRow(statementOf(M_CANGSHAN, month));
        assertThat(st2.get("verify_count")).isEqualTo(2);

        // 明细行：每条有效记录一行，补录的备注「后台补录」；已撤销的不入明细
        List<Map<String, Object>> items1 = itemsOf(statementOf(M_NIANGZIGUAN, month));
        assertThat(items1).hasSize(3);
        assertThat(items1.stream().map(row -> ((Number) row.get("verify_record_id")).longValue()).toList())
                .containsExactlyInAnyOrder(r1, r2, r3);
        Map<String, Object> supplementRow = items1.stream()
                .filter(row -> ((Number) row.get("verify_record_id")).longValue() == r2).findFirst().orElseThrow();
        assertThat(supplementRow.get("remark")).isEqualTo("后台补录");
        assertThat(items1).allSatisfy(row -> {
            assertThat(row.get("item_type")).isEqualTo(1);
            assertThat(((BigDecimal) row.get("amount")).compareTo(new BigDecimal("25.00"))).isZero();
            assertThat(row.get("card_no_tail")).asString().hasSize(4);
            assertThat(row.get("holder_mask")).isEqualTo("张 *");
        });

        // 核销记录挂到结算单上（settle_status 仍为 0，付款后才置 1）；已撤销的不挂
        for (long id : new long[]{r1, r2, r3}) {
            assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, id))
                    .isEqualTo(statementOf(M_NIANGZIGUAN, month));
            assertThat(jdbc.queryForObject("SELECT settle_status FROM t_verify_record WHERE id = ?", Integer.class, id))
                    .isZero();
        }
        for (long id : new long[]{r4, r5}) {
            assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, id))
                    .isEqualTo(statementOf(M_CANGSHAN, month));
        }
        assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, cancelled))
                .isNull();

        // 审计：按月份一条汇总 + 每张草稿一条
        assertThat(auditLogs("statement_generate")).hasSize(3);
        assertThat(auditLogs("statement_generate").stream().anyMatch(row ->
                "settle_month".equals(row.get("target_type")) && month.equals(row.get("target_id")))).isTrue();
    }

    /** 同月已存在不重复生成（幂等）。 */
    @Test
    void generateIsIdempotentAndSkipsExisting() throws Exception {
        String month = lastMonthStr();
        long card = seedCard();
        seedVerifyRecord(card, M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        seedVerifyRecord(card, M_CANGSHAN, lastMonthDay(6, 9), "25.00");
        // 藏山上月已出过单 → 不重复生成，娘子关照常生成
        long existing = seedStatement(M_CANGSHAN, month, 1, "25.00");
        String fin = adminLogin("fin01");

        JsonNode first = data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r1"), fin));
        assertThat(first.get("generated").asInt()).isEqualTo(1);
        JsonNode second = data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r2"), fin));
        assertThat(second.get("generated").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_settle_statement WHERE settle_month = ?", Integer.class, month))
                .isEqualTo(2);
        assertThat(statementRow(existing).get("status")).isEqualTo(1);
    }

    /** 必测用例 #22：累计超 33.30 的卡出现在超封顶清单，草稿结算单的封顶核减 = 建议核减额。 */
    @Test
    void previewListsOverCapCardsAndGenerateAppliesSuggestedDeduction() throws Exception {
        String month = lastMonthStr();
        long overCap = seedCard();
        seedVerifyRecord(overCap, M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        seedVerifyRecord(overCap, M_CANGSHAN, lastMonthDay(12, 9), "25.00");
        seedVerifyRecord(overCap, M_NIANGZIGUAN, lastMonthDay(19, 9), "25.00");
        long normal = seedCard();
        seedVerifyRecord(normal, M_GUANSHAN, lastMonthDay(3, 9), "18.00");
        String ops = adminLogin("ops01");

        JsonNode before = data(get("/api/v1/admin/settle/preview?month=" + month, ops));
        assertThat(before.get("capTotal").asText()).isEqualTo("41.70");
        assertThat(before.get("capList")).hasSize(1);
        JsonNode capCard = before.get("capList").get(0);
        assertThat(capCard.get("cardId").asLong()).isEqualTo(overCap);
        assertThat(capCard.get("cardNoTail").asText()).isEqualTo(Yq.Masks.tail(cardNoOf(overCap), 4));
        assertThat(capCard.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(capCard.get("totalCount").asInt()).isEqualTo(3);
        assertThat(capCard.get("totalAmount").asText()).isEqualTo("75.00");
        assertThat(capCard.get("overCap").asText()).isEqualTo("41.70");
        assertThat(capCard.get("suggestDeduction").asText()).isEqualTo("41.70");
        assertThat(capCard.get("byMerchant")).hasSize(2);
        // 按核销时间先后：藏山（12 日）先触顶，娘子关（19 日）全额核减
        assertThat(capCard.get("byMerchant").get(0).get("merchantName").asText()).isEqualTo(M_CANGSHAN_NAME);
        assertThat(capCard.get("byMerchant").get(0).get("amount").asText()).isEqualTo("16.70");
        assertThat(capCard.get("byMerchant").get(1).get("merchantName").asText()).isEqualTo(M_NIANGZIGUAN_NAME);
        assertThat(capCard.get("byMerchant").get(1).get("amount").asText()).isEqualTo("25.00");

        assertThat(before.get("statements")).hasSize(3);
        JsonNode draft = statementOf(before, M_NIANGZIGUAN);
        // 未出单：id 为 null（non_null 序列化下不输出该字段）
        assertThat(draft.has("id")).isFalse();
        assertThat(draft.get("generated").asBoolean()).isFalse();
        assertThat(draft.get("status").asInt()).isZero();
        assertThat(draft.get("statusName").asText()).isEqualTo("草稿");
        assertThat(draft.get("verifyCount").asInt()).isEqualTo(2);
        assertThat(draft.get("unitPrice").asText()).isEqualTo("25.00");
        assertThat(draft.get("countAmount").asText()).isEqualTo("50.00");
        assertThat(draft.get("adjustAmount").asText()).isEqualTo("0.00");
        assertThat(draft.get("capDeduction").asText()).isEqualTo("-25.00");
        assertThat(draft.get("payableAmount").asText()).isEqualTo("25.00");
        assertThat(statementOf(before, M_CANGSHAN).get("capDeduction").asText()).isEqualTo("-16.70");
        assertThat(statementOf(before, M_CANGSHAN).get("payableAmount").asText()).isEqualTo("8.30");
        assertThat(statementOf(before, M_GUANSHAN).get("capDeduction").asText()).isEqualTo("0.00");

        data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r1"), ops));

        JsonNode after = data(get("/api/v1/admin/settle/preview?month=" + month, ops));
        JsonNode generated = statementOf(after, M_NIANGZIGUAN);
        assertThat(generated.get("generated").asBoolean()).isTrue();
        assertThat(generated.get("id").asLong()).isEqualTo(statementOf(M_NIANGZIGUAN, month));
        assertThat(generated.get("status").asInt()).isZero();
        assertThat(generated.get("capDeduction").asText()).isEqualTo("-25.00");
        assertThat(generated.get("payableAmount").asText()).isEqualTo("25.00");
        // 出单后超封顶清单仍可见（财务要据此确认）
        assertThat(after.get("capList")).hasSize(1);
        assertThat(after.get("capTotal").asText()).isEqualTo("41.70");
    }

    /** 必测用例 #36：出单后才补录的上月记录归入补录当月结算单并备注「跨月补录」；封顶累计仍按实际核销日。 */
    @Test
    void crossMonthSupplementIsCarriedIntoCurrentStatement() throws Exception {
        String month = lastMonthStr();
        YearMonth previous = lastMonth().minusMonths(1);
        long card = seedCard();
        // 上上月的记录（当时的结算单已出，这里不补那张单，只造「未挂单」的补录记录）
        long carriedSupplement = seedVerifyRecord(card, M_CANGSHAN,
                previous.atDay(20).atTime(15, 0), "25.00", 3, 0L);
        long earlier = seedVerifyRecord(card, M_NIANGZIGUAN, previous.atDay(10).atTime(9, 0), "25.00");
        // 上月的正常核销
        long inMonth = seedVerifyRecord(card, M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");

        JsonNode data = data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r1"),
                adminLogin("admin")));

        assertThat(data.get("generated").asInt()).isEqualTo(2);
        long cangshan = statementOf(M_CANGSHAN, month);
        List<Map<String, Object>> items = itemsOf(cangshan);
        // 藏山上月没有正常核销，结算单里只有这一条跨月补录
        assertThat(items).hasSize(1);
        assertThat(((Number) items.get(0).get("verify_record_id")).longValue()).isEqualTo(carriedSupplement);
        assertThat(items.get(0).get("remark")).isEqualTo("跨月补录");
        Map<String, Object> st = statementRow(cangshan);
        assertThat(st.get("verify_count")).isEqualTo(1);
        assertThat(((BigDecimal) st.get("count_amount")).compareTo(new BigDecimal("25.00"))).isZero();
        // 封顶按实际核销日累计：上上月娘子关 25 + 藏山 25（计费 8.30）→ 藏山这笔核减 16.70，落在本次出单的藏山结算单上
        assertThat(((BigDecimal) st.get("cap_deduction")).compareTo(new BigDecimal("-16.70"))).isZero();
        assertThat(((BigDecimal) st.get("payable_amount")).compareTo(new BigDecimal("8.30"))).isZero();
        // 上月的娘子关一笔：封顶已满，全额核减；上上月那笔正常记录按「跨月结转」计入按次金额
        Map<String, Object> niangziguan = statementRow(statementOf(M_NIANGZIGUAN, month));
        assertThat(niangziguan.get("verify_count")).isEqualTo(2);
        assertThat(((BigDecimal) niangziguan.get("count_amount")).compareTo(new BigDecimal("50.00"))).isZero();
        assertThat(((BigDecimal) niangziguan.get("cap_deduction")).compareTo(new BigDecimal("-25.00"))).isZero();
        assertThat(((BigDecimal) niangziguan.get("payable_amount")).compareTo(new BigDecimal("25.00"))).isZero();
        // 上上月那笔更早的记录没有被当成本次出单（它已经计费、不是补录）
        assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, earlier))
                .as("未挂单且非补录的往月记录按「跨月结转」归入本次出单")
                .isEqualTo(statementOf(M_NIANGZIGUAN, month));
        assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, inMonth))
                .isEqualTo(statementOf(M_NIANGZIGUAN, month));
        List<Map<String, Object>> niangziguanItems = itemsOf(statementOf(M_NIANGZIGUAN, month));
        assertThat(niangziguanItems).hasSize(2);
        assertThat(niangziguanItems.stream().filter(row -> "跨月结转".equals(row.get("remark"))).count()).isEqualTo(1);
    }

    /** 已付款的旧结算单里后来被判不计费的记录，在下月结算单里以红字行冲减（文档 5.13 #10）。 */
    @Test
    void excludedRecordsOfPaidStatementAreReversedInNextStatement() throws Exception {
        String month = lastMonthStr();
        YearMonth previous = lastMonth().minusMonths(1);
        long paidStatement = seedStatement(M_GUANSHAN, previous.toString(), 3, "18.00");
        long card = seedCard();
        long excluded = seedVerifyRecord(card, M_GUANSHAN, previous.atDay(15).atTime(9, 0), "18.00");
        attachRecords(paidStatement, excluded);
        markExclude(excluded, true, "同设备短时多笔");
        long inMonth = seedVerifyRecord(card, M_GUANSHAN, lastMonthDay(5, 9), "18.00");

        JsonNode data = data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r1"),
                adminLogin("fin01")));

        assertThat(data.get("generated").asInt()).isEqualTo(1);
        long statement = statementOf(M_GUANSHAN, month);
        Map<String, Object> st = statementRow(statement);
        assertThat(((BigDecimal) st.get("count_amount")).compareTo(new BigDecimal("18.00"))).isZero();
        assertThat(((BigDecimal) st.get("adjust_amount")).compareTo(new BigDecimal("-18.00"))).isZero();
        assertThat(((BigDecimal) st.get("payable_amount")).compareTo(BigDecimal.ZERO)).isZero();
        List<Map<String, Object>> items = itemsOf(statement);
        assertThat(items).hasSize(2);
        Map<String, Object> red = items.stream().filter(row -> ((Number) row.get("item_type")).intValue() == 2)
                .findFirst().orElseThrow();
        assertThat(((Number) red.get("verify_record_id")).longValue()).isEqualTo(excluded);
        assertThat(((BigDecimal) red.get("amount")).compareTo(new BigDecimal("-18.00"))).isZero();
        assertThat(red.get("remark")).isEqualTo("同设备短时多笔");
        assertThat(items.stream().anyMatch(row -> ((Number) row.get("verify_record_id")).longValue() == inMonth)).isTrue();

        // 再出一次不会重复冲减
        data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "r2"), adminLogin("fin01")));
        assertThat(itemsOf(statement).stream().filter(row -> ((Number) row.get("item_type")).intValue() == 2).count())
                .isEqualTo(1);
    }

    @Test
    void generateRejectsBadMonthMissingRequestIdAndWrongAudience() throws Exception {
        String fin = adminLogin("fin01");
        // 当前月 / 未来月不能出单
        assertCode(post("/api/v1/admin/settle/generate",
                Map.of("month", YearMonth.from(Yq.today()).toString(), "requestId", "r1"), fin), ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/generate", Map.of("month", "2026-13", "requestId", "r1"), fin),
                ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/generate", Map.of("month", "202611", "requestId", "r1"), fin),
                ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/generate", Map.of("month", lastMonthStr()), fin), ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/generate", null, fin), ErrorCode.PARAM);
        // 未登录 / 持卡人 token
        assertCode(post("/api/v1/admin/settle/generate", Map.of("month", lastMonthStr(), "requestId", "r1"), null),
                ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/admin/settle/generate",
                Map.of("month", lastMonthStr(), "requestId", "r1"), userToken("gen-user")), ErrorCode.UNAUTHORIZED);
        // 超管也可以出单
        assertThat(data(post("/api/v1/admin/settle/generate",
                Map.of("month", lastMonthStr(), "requestId", "r1"), adminLogin("admin"))).get("generated").asInt())
                .isZero();
    }

    @Test
    void previewRejectsBadMonthAndRequiresAdmin() throws Exception {
        assertCode(get("/api/v1/admin/settle/preview", adminLogin("ops01")), ErrorCode.PARAM);
        assertCode(get("/api/v1/admin/settle/preview?month=2026-1", adminLogin("ops01")), ErrorCode.PARAM);
        assertCode(get("/api/v1/admin/settle/preview?month=" + lastMonthStr(), null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/settle/preview?month=" + lastMonthStr(), ticketToken(1)), ErrorCode.UNAUTHORIZED);
        // 没有任何核销的月份：空列表
        JsonNode empty = data(get("/api/v1/admin/settle/preview?month=" + lastMonth().minusYears(1), adminLogin("fin01")));
        assertThat(empty.get("statements")).isEmpty();
        assertThat(empty.get("capList")).isEmpty();
        assertThat(empty.get("capTotal").asText()).isEqualTo("0.00");
    }

    private long statementOf(long merchantId, String month) {
        return jdbc.queryForObject("SELECT id FROM t_settle_statement WHERE merchant_id = ? AND settle_month = ?",
                Long.class, merchantId, month);
    }

    private static JsonNode statementOf(JsonNode preview, long merchantId) {
        for (JsonNode node : preview.get("statements")) {
            if (node.get("merchantId").asLong() == merchantId) {
                return node;
            }
        }
        throw new AssertionError("预览里没有商户 " + merchantId + "：" + preview);
    }
}
