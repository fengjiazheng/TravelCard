package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 撤销 #28（文档 4.2 V5、5.6；9.3 用例 #10、#11、#33）：仅本人、时限内、原因必填、active_date 置空、卡次数 −1。 */
class VerifyCancelTest extends VerifyTestBase {

    /** 建卡（可选初始核销次数）并造一条本人在 minutesAgo 分钟前的有效记录，返回 [recordId, cardId, cardNo]。 */
    private Object[] ownRecord(long accountId, long merchantId, int verifyCount, long minutesAgo) {
        long holderId = insertHolder("mock_cancel_" + System.nanoTime());
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1, Yq.today().minusDays(10), Yq.today().plusDays(300), verifyCount);
        LocalDateTime at = Yq.now().minusMinutes(minutesAgo);
        long recordId = VerifyFixtures.insertRecord(jdbc, cardId, cardNo, merchantId, merchantId == 1 ? "娘子关景区" : "藏山景区",
                accountId, at, 1, VerifyTypes.RECORD_ACTIVE, Yq.today(), "25.00");
        return new Object[]{recordId, cardId, cardNo};
    }

    private Object[] ownRecord(long accountId, int verifyCount, long minutesAgo) {
        return ownRecord(accountId, 1L, verifyCount, minutesAgo);
    }

    private JsonNode cancel(String token, long recordId, String reason, String remark) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reason", reason);
        if (remark != null) {
            body.put("remark", remark);
        }
        body.put("requestId", uuid());
        return post("/api/v1/verify/" + recordId + "/cancel", body, token);
    }

    @Test
    void cancelWithinThreeMinutesRestoresCountAndKeepsVerifyDate() throws Exception {
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        String token = verifyToken(accountId, 1L, VerifyTypes.ROLE_TICKET);
        Object[] rec = ownRecord(accountId, 1, 3);
        long recordId = (Long) rec[0];
        long cardId = (Long) rec[1];

        JsonNode data = data(cancel(token, recordId, "误扫", "游客走错闸口"));
        assertThat(data.get("ok").asBoolean()).isTrue();
        assertThat(data.get("recordId").asLong()).isEqualTo(recordId);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_verify_record WHERE id = ?", recordId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(VerifyTypes.RECORD_CANCELLED);
        assertThat(row.get("active_date")).isNull();
        // verify_date 保留原值（= 核销时间所在日）
        assertThat(((java.sql.Date) row.get("verify_date")).toLocalDate())
                .isEqualTo(((LocalDateTime) row.get("verify_time")).toLocalDate());
        assertThat(row.get("cancel_reason")).isEqualTo("误扫；游客走错闸口");
        assertThat(row.get("cancel_time")).isNotNull();
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isZero();
        assertThat(VerifyFixtures.auditCount(jdbc, "cancel", recordId)).isEqualTo(1);
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Price");
    }

    @Test
    void managerCanCancelOwnRecordAndReasonWithoutRemark() throws Exception {
        long managerId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_MANAGER, true);
        String token = verifyToken(managerId, 1L, VerifyTypes.ROLE_MANAGER);
        Object[] rec = ownRecord(managerId, 2, 1);
        assertThat(data(cancel(token, (Long) rec[0], "设备故障", null)).get("ok").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM t_verify_record WHERE id = ?", String.class, rec[0]))
                .isEqualTo("设备故障");
        assertThat(cardSpi.findById((Long) rec[1]).orElseThrow().verifyCount()).isEqualTo(1);
    }

    @Test
    void cancelThenVerifyAgainSucceeds() throws Exception {
        // 用例 #33：核销 → 撤销 → 再核销，第二次成功，旧记录保留为已撤销
        long accountId = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        String token = verifyToken(accountId, 1L, VerifyTypes.ROLE_TICKET);
        long holderId = insertHolder("mock_cancel_again");
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cardNo", cardNo);
        body.put("verifyType", 2);
        body.put("requestId", uuid());
        long first = data(post("/api/v1/verify", body, token)).get("recordId").asLong();
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isEqualTo(1);
        assertThat(data(cancel(token, first, "未入园", null)).get("ok").asBoolean()).isTrue();
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isZero();

        body.put("requestId", uuid());
        long second = data(post("/api/v1/verify", body, token)).get("recordId").asLong();
        assertThat(second).isNotEqualTo(first);
        assertThat(cardSpi.findById(cardId).orElseThrow().verifyCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM t_verify_record WHERE id = ?", Integer.class, first))
                .isEqualTo(VerifyTypes.RECORD_CANCELLED);
        assertThat(jdbc.queryForObject("SELECT status FROM t_verify_record WHERE id = ?", Integer.class, second))
                .isEqualTo(VerifyTypes.RECORD_ACTIVE);
    }

    @Test
    void cancelIsRejectedWhenNotAllowed() throws Exception {
        long me = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        String token = verifyToken(me, 1L, VerifyTypes.ROLE_TICKET);
        long colleague = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        long otherMerchant = insertVerifyAccount(uniqueAccount(), 2L, VerifyTypes.ROLE_TICKET, true);

        // 非本人（同景区另一账号）
        Object[] theirs = ownRecord(colleague, 1, 1);
        JsonNode res = cancel(token, (Long) theirs[0], "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("只能撤销本人操作的记录");

        // 别的景区
        Object[] other = ownRecord(otherMerchant, 2L, 1, 1);
        res = cancel(token, (Long) other[0], "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("只能撤销本景区的记录");

        // 15 分钟前的记录（用例 #11）
        Object[] old = ownRecord(me, 1, 15);
        res = cancel(token, (Long) old[0], "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("已超过 " + paramService.getInt("verify.cancel_minutes") + " 分钟，请联系运营处理");

        // 已撤销
        Object[] twice = ownRecord(me, 1, 1);
        assertThat(data(cancel(token, (Long) twice[0], "误扫", null)).get("ok").asBoolean()).isTrue();
        res = cancel(token, (Long) twice[0], "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("该记录已撤销");

        // 原因不合法 / 缺 requestId / 记录不存在
        Object[] mine = ownRecord(me, 1, 1);
        res = cancel(token, (Long) mine[0], "随便写的", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("撤销原因只能是：误扫 / 未入园 / 设备故障");
        res = post("/api/v1/verify/" + mine[0] + "/cancel", Map.of("reason", "误扫"), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("requestId");
        res = cancel(token, 999999L, "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("记录不存在");

        // 补录记录（account_id = 0）
        long holderId = insertHolder("mock_cancel_supp");
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        long supplement = VerifyFixtures.insertRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, Yq.now().minusMinutes(1),
                3, VerifyTypes.RECORD_ACTIVE, Yq.today(), "25.00");
        res = cancel(token, supplement, "误扫", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("补录记录请在后台逐笔复核处理");

        // 上面被拒的撤销一条都没生效
        assertThat(jdbc.queryForObject("SELECT status FROM t_verify_record WHERE id = ?", Integer.class, theirs[0]))
                .isEqualTo(VerifyTypes.RECORD_ACTIVE);
        assertThat(cardSpi.findById((Long) theirs[1]).orElseThrow().verifyCount()).isEqualTo(1);

        // 无 token / 其它登录态
        assertCode(cancel(null, (Long) mine[0], "误扫", null), ErrorCode.UNAUTHORIZED);
        assertCode(cancel(userToken("cancel"), (Long) mine[0], "误扫", null), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void cancelIsIdempotentOnActiveDateOnly() throws Exception {
        long me = insertVerifyAccount(uniqueAccount(), 1L, VerifyTypes.ROLE_TICKET, true);
        String token = verifyToken(me, 1L, VerifyTypes.ROLE_TICKET);
        Object[] rec = ownRecord(me, 1, 2);
        assertThat(data(cancel(token, (Long) rec[0], "误扫", "备注超过")).get("ok").asBoolean()).isTrue();
        LocalDate verifyDate = jdbc.queryForObject("SELECT verify_date FROM t_verify_record WHERE id = ?",
                LocalDate.class, rec[0]);
        assertThat(verifyDate).isNotNull();
        assertThat(jdbc.queryForObject("SELECT active_date FROM t_verify_record WHERE id = ?", LocalDate.class, rec[0]))
                .isNull();
    }
}
