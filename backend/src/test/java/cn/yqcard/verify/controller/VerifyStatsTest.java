package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 统计 #30（文档 4.2 V6）：本景区今日有效 / 今日撤销 / 本月有效，不含金额。 */
class VerifyStatsTest extends VerifyTestBase {

    private record Baseline(long todayCount, long todayCancelled, long monthCount) {
    }

    private long holderId;

    private Baseline stats(String token) throws Exception {
        JsonNode data = data(get("/api/v1/verify/stats", token));
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Price");
        return new Baseline(data.get("todayCount").asLong(), data.get("todayCancelled").asLong(),
                data.get("monthCount").asLong());
    }

    /** 一卡一条（同卡同景区同日只能有一条有效记录），返回记录 id。 */
    private long activeRecord(long merchantId, String merchantName, long accountId, java.time.LocalDateTime at, int type) {
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        return VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, merchantId, merchantName, accountId, at, type);
    }

    @Test
    void statsCountWholeMerchantRegardlessOfAccount() throws Exception {
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        String token = verifyToken(accountId, 1L, VerifyTypes.ROLE_TICKET);
        Baseline before = stats(token);
        holderId = insertHolder("mock_stats");
        long colleague = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);

        // 今天 +2 有效 +1 撤销
        activeRecord(1, "娘子关景区", accountId, Yq.today().atTime(9, 0), 1);
        activeRecord(1, "娘子关景区", colleague, Yq.today().atTime(10, 0), 2);
        long cancelled = activeRecord(1, "娘子关景区", accountId, Yq.today().atTime(11, 0), 1);
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);
        // 别的景区的不算
        activeRecord(2, "藏山景区", accountId, Yq.today().atTime(12, 0), 1);

        Baseline after = stats(token);
        assertThat(after.todayCount()).isEqualTo(before.todayCount() + 2);
        assertThat(after.todayCancelled()).isEqualTo(before.todayCancelled() + 1);
        assertThat(after.monthCount()).isEqualTo(before.monthCount() + 2);

        // 管理员看到的数字一样（本景区全部账号）
        long managerId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_MANAGER, true);
        Baseline manager = stats(verifyToken(managerId, 1L, VerifyTypes.ROLE_MANAGER));
        assertThat(manager).isEqualTo(after);

        // 另一个景区只看自己的
        activeRecord(3, "冠山景区", accountId, Yq.today().atTime(13, 0), 1);
        Baseline three = stats(newTicketToken(3L));
        assertThat(three.todayCount()).isEqualTo(1);
        assertThat(three.monthCount()).isEqualTo(1);
    }

    @Test
    void yesterdayOnlyCountsTowardMonth() throws Exception {
        String token = newTicketToken(1L);
        Baseline before = stats(token);
        holderId = insertHolder("mock_stats_y");
        boolean sameMonth = Yq.today().minusDays(1).getMonth() == Yq.today().getMonth()
                && Yq.today().minusDays(1).getYear() == Yq.today().getYear();
        org.junit.jupiter.api.Assumptions.assumeTrue(sameMonth, "昨天不在本月，无法断言月统计");

        activeRecord(1, "娘子关景区", 0, Yq.today().minusDays(1).atTime(9, 0), 1);
        Baseline after = stats(token);
        assertThat(after.todayCount()).isEqualTo(before.todayCount());
        assertThat(after.todayCancelled()).isEqualTo(before.todayCancelled());
        assertThat(after.monthCount()).isEqualTo(before.monthCount() + 1);
    }

    @Test
    void requiresVerifyToken() throws Exception {
        assertCode(get("/api/v1/verify/stats", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/stats", userToken("stats")), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/stats", operatorToken()), ErrorCode.UNAUTHORIZED);
    }
}
