package cn.yqcard.platform.dashboard;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.platform.PlatformStatsTestBase;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.mapper.SettleStatementMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

/** 工作台（接口 #50，文档 4.4 B1 简版看板）：KPI、渠道进度、待办、景区核销排行。 */
class DashboardApiTest extends PlatformStatsTestBase {

    private static final String URL = "/api/v1/admin/dashboard";

    @Autowired
    private SettleStatementMapper statementMapper;

    private static JsonNode byKey(JsonNode array, String field, String value) {
        for (JsonNode node : array) {
            if (value.equals(node.get(field).asText())) {
                return node;
            }
        }
        throw new AssertionError(array + " 里没有 " + field + "=" + value);
    }

    private static void assertMoney(JsonNode node, String field, String expected) {
        assertThat(new BigDecimal(node.get(field).asText()).compareTo(new BigDecimal(expected)))
                .as("%s 应为 %s，实际 %s", field, expected, node.get(field).asText()).isZero();
    }

    @Test
    void dashboardAggregatesKpiChannelProgressTodosAndMerchantRank() throws Exception {
        YearMonth thisMonth = YearMonth.from(Yq.today());
        String month = thisMonth.toString();
        // 测试库里可能有其它用例提交的残留数据（如已支付订单），待办按增量断言
        String ops = adminLogin("ops01");
        JsonNode before = data(get(URL, ops));
        long paidNotOpenedBefore = byKey(before.get("todos"), "type", "paid_not_opened").get("count").asLong();
        // 卡：三种渠道各一张，其中市民卡有核销
        seedCard(1, 0);
        long citizen = seedCard(2, 1);
        seedCard(3, 0);
        jdbc.update("INSERT INTO t_verify_record (card_id, card_no, holder_mask, merchant_id, merchant_name, account_id,"
                        + " verify_time, verify_date, verify_type, request_id, status, active_date, settle_price)"
                        + " VALUES (?, ?, '张 *', 1, '娘子关景区', 0, NOW(), CURDATE(), 1, ?, 1, CURDATE(), 25.00)",
                citizen, cardNo(citizen), "req-dash-" + System.nanoTime());
        // 持卡人：待审学生证 1 人；撤回授权 1 人（异常实名待处理）
        seedHolder(0, 1);
        seedHolder(1, 0);
        // 已支付未开卡的订单 1 笔
        OrderEntity order = newOrder(userId("dash-user"), 1, "98.00");
        jdbc.update("UPDATE t_order SET status = 1, pay_time = NOW() WHERE id = ?", order.getId());
        // 结算单：上月草稿 1 张（待财务确认核减）；本月有异议 1 张、待确认 1 张
        seedStatement(1, thisMonth.minusMonths(1).toString(), 0);
        seedStatement(2, month, 4);
        seedStatement(3, month, 1);

        JsonNode data = data(get(URL, ops));

        assertThat(data.get("month").asText()).isEqualTo(month);
        JsonNode kpi = data.get("kpi");
        assertThat(kpi.get("soldCards").asLong()).isEqualTo(3);
        assertThat(kpi.get("verifiedCards").asLong()).isEqualTo(1);
        assertMoney(kpi, "verifyRate", "33.33");
        assertThat(kpi.get("monthVerify").asLong()).isEqualTo(1);
        assertThat(kpi.get("pendingStatements").asLong()).isEqualTo(1);

        JsonNode channelProgress = data.get("channelProgress");
        assertThat(channelProgress).hasSize(3);
        assertProgress(byKey(channelProgress, "channelName", "工会"), 1, 20000, "0.01");
        assertProgress(byKey(channelProgress, "channelName", "市民"), 1, 7000, "0.01");
        assertProgress(byKey(channelProgress, "channelName", "学生"), 1, 3000, "0.03");

        JsonNode todos = data.get("todos");
        assertThat(todos).hasSize(5);
        assertTodo(byKey(todos, "type", "student_verify"), 1, "/holders/verify");
        assertTodo(byKey(todos, "type", "abnormal_holder"), 1, "/holders/verify");
        assertThat(byKey(todos, "type", "paid_not_opened").get("count").asLong()).isEqualTo(paidNotOpenedBefore + 1);
        assertTodo(byKey(todos, "type", "cap_confirm"), 1, "/settle?status=0");
        assertTodo(byKey(todos, "type", "objection"), 1, "/settle?status=4");

        JsonNode rank = data.get("merchantRank");
        assertThat(rank).hasSize(3);
        // 娘子关：本月有核销、未出单 → 按记录试算
        JsonNode live = byKey(rank, "merchantName", "娘子关景区");
        assertThat(live.get("verifyCount").asLong()).isEqualTo(1);
        assertMoney(live, "unitPrice", "25.00");
        assertMoney(live, "countAmount", "25.00");
        assertMoney(live, "capDeduction", "0.00");
        assertMoney(live, "payableAmount", "25.00");
        assertThat(live.get("statementStatus")).isNull();
        // 藏山：已出单（有异议）→ 取结算单
        JsonNode issued = byKey(rank, "merchantName", "藏山景区");
        assertThat(issued.get("statementStatus").asInt()).isEqualTo(4);
        assertThat(issued.get("verifyCount").asLong()).isEqualTo(2);
        assertMoney(issued, "payableAmount", "50.00");
        // 排行按核销次数倒序
        assertThat(rank.get(0).get("verifyCount").asLong()).isGreaterThanOrEqualTo(rank.get(1).get("verifyCount").asLong());
        assertThat(rank.get(1).get("verifyCount").asLong()).isGreaterThanOrEqualTo(rank.get(2).get("verifyCount").asLong());
    }

    @Test
    void dashboardAcceptsMonthParamAndRequiresAdminRole() throws Exception {
        assertCode(get(URL, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(URL, userToken("dash-user")), ErrorCode.UNAUTHORIZED);
        assertCode(get(URL, verifyToken(1, 1, 2)), ErrorCode.UNAUTHORIZED);
        assertCode(get(URL + "?month=2026-1", adminLogin("ops01")), ErrorCode.PARAM);
        assertCode(get(URL + "?month=abc", adminLogin("fin01")), ErrorCode.PARAM);
        for (String account : new String[]{"ops01", "fin01", "admin"}) {
            JsonNode data = data(get(URL, adminLogin(account)));
            assertThat(data.get("month").asText()).isEqualTo(YearMonth.from(Yq.today()).toString());
            assertThat(data.get("kpi").get("soldCards").asLong()).isZero();
            assertThat(data.get("kpi").get("verifyRate").asText()).isEqualTo("0.00");
            assertThat(data.get("merchantRank")).isEmpty();
            assertThat(data.get("todos")).hasSize(5);
        }
        String last = YearMonth.from(Yq.today()).minusMonths(1).toString();
        assertThat(data(get(URL + "?month=" + last, adminLogin("ops01"))).get("month").asText()).isEqualTo(last);
    }

    private long seedCard(int channelType, int verifyCount) {
        String cardNo = "YQ26" + String.format("%08d", Math.abs(System.nanoTime() % 100000000));
        jdbc.update("INSERT INTO t_card (card_no, product_id, seq_no, channel_type, source_type, status, start_date,"
                        + " expire_date, verify_count) VALUES (?, 1, 1, ?, 1, 1, CURDATE(), CURDATE(), ?)",
                cardNo, channelType, verifyCount);
        return jdbc.queryForObject("SELECT id FROM t_card WHERE card_no = ?", Long.class, cardNo);
    }

    private String cardNo(long cardId) {
        return jdbc.queryForObject("SELECT card_no FROM t_card WHERE id = ?", String.class, cardId);
    }

    private void seedHolder(int verifyStatus, int authStatus) {
        jdbc.update("INSERT INTO t_card_holder (real_name, id_card_enc, id_card_hash, id_card_head, id_card_tail, mobile,"
                        + " mobile_tail, holder_type, verify_status, auth_status)"
                        + " VALUES ('enc', 'enc', SHA2(?, 256), '1403', '1234', 'enc', '5678', 2, ?, ?)",
                "id-" + System.nanoTime(), verifyStatus, authStatus);
    }

    private void seedStatement(long merchantId, String settleMonth, int status) {
        SettleStatementEntity st = new SettleStatementEntity();
        st.setMerchantId(merchantId);
        st.setMerchantName(jdbc.queryForObject("SELECT merchant_name FROM t_merchant WHERE id = ?", String.class, merchantId));
        st.setSettleMonth(settleMonth);
        st.setVersion(1);
        st.setVerifyCount(2);
        st.setUnitPrice(new BigDecimal("25.00"));
        st.setCountAmount(new BigDecimal("50.00"));
        st.setAdjustAmount(BigDecimal.ZERO);
        st.setCapDeduction(BigDecimal.ZERO);
        st.setPayableAmount(new BigDecimal("50.00"));
        st.setStatus(status);
        st.setConfirmDeadline(YearMonth.parse(settleMonth).plusMonths(1).atDay(10));
        st.setReviewRounds(0);
        statementMapper.insert(st);
    }

    private static void assertProgress(JsonNode node, long actual, long target, String rate) {
        assertThat(node.get("actual").asLong()).isEqualTo(actual);
        assertThat(node.get("target").asLong()).isEqualTo(target);
        assertMoney(node, "rate", rate);
    }

    private static void assertTodo(JsonNode node, long count, String linkPrefix) {
        assertThat(node.get("count").asLong()).isEqualTo(count);
        assertThat(node.get("link").asText()).startsWith(linkPrefix);
    }
}
