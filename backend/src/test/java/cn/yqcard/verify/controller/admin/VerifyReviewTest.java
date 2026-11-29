package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 逐笔复核 #77（文档 4.4 B8、5.9.5）：标记不计费须填原因、恢复计费清空原因、只对有效未付款记录、写审计。 */
class VerifyReviewTest extends VerifyTestBase {

    private record Rec(long id, long cardId, String cardNo) {
    }

    private Rec activeRecord(int seq) {
        long holderId = insertHolder("mock_review_" + System.nanoTime() + "_" + seq);
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        long id = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0,
                Yq.today().atTime(9, 0).plusMinutes(seq), 1);
        return new Rec(id, cardId, cardNo);
    }

    private JsonNode review(long id, Object settleExclude, String reason, Long statementId, String token)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (settleExclude != null) {
            body.put("settleExclude", settleExclude);
        }
        if (reason != null) {
            body.put("reason", reason);
        }
        if (statementId != null) {
            body.put("statementId", statementId);
        }
        body.put("requestId", uuid());
        return post("/api/v1/admin/verify-records/" + id + "/review", body, token);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM t_verify_record WHERE id = ?", id);
    }

    @Test
    void markExcludedThenRestore() throws Exception {
        Rec rec = activeRecord(1);
        String token = operatorToken();

        JsonNode res = review(rec.id(), 1, "同设备短时多笔", null, token);
        assertThat(data(res).get("ok").asBoolean()).isTrue();
        Map<String, Object> row = row(rec.id());
        assertThat(((Number) row.get("settle_exclude")).intValue()).isEqualTo(VerifyTypes.EXCLUDE_YES);
        assertThat(row.get("exclude_reason")).isEqualTo("同设备短时多笔");
        assertThat(row.get("exclude_time")).isNotNull();
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(VerifyTypes.RECORD_ACTIVE);
        assertThat(VerifyFixtures.auditCount(jdbc, "review", rec.id())).isEqualTo(1);
        String after = jdbc.queryForObject("SELECT after_json FROM t_audit_log WHERE action = 'review' AND target_id = ?",
                String.class, String.valueOf(rec.id()));
        assertThat(after).contains("同设备短时多笔").contains("settleExclude");

        // 恢复计费：原因清空
        assertThat(data(review(rec.id(), 0, null, null, token)).get("ok").asBoolean()).isTrue();
        row = row(rec.id());
        assertThat(((Number) row.get("settle_exclude")).intValue()).isEqualTo(VerifyTypes.EXCLUDE_NO);
        assertThat(row.get("exclude_reason")).isNull();
        assertThat(row.get("exclude_time")).isNotNull();
        assertThat(VerifyFixtures.auditCount(jdbc, "review", rec.id())).isEqualTo(2);
        // 不计费后不再可结算
        assertThat(data(review(rec.id(), 1, "再标一次", null, token)).get("ok").asBoolean()).isTrue();
        assertThat(((Number) row(rec.id()).get("settle_exclude")).intValue()).isEqualTo(1);
    }

    @Test
    void statementIdIsStoredAndIdempotentMarkIsNoop() throws Exception {
        Rec rec = activeRecord(2);
        String token = operatorToken();
        assertThat(data(review(rec.id(), 1, "重复入园", 555L, token)).get("ok").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, rec.id()))
                .isEqualTo(555L);

        // 同样目标再标一次：幂等 ok，不再写审计
        assertThat(data(review(rec.id(), 1, "重复入园", null, token)).get("ok").asBoolean()).isTrue();
        assertThat(VerifyFixtures.auditCount(jdbc, "review", rec.id())).isEqualTo(1);
        // 恢复计费不带结算单：statement_id 保留
        review(rec.id(), 0, null, null, token);
        assertThat(jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, rec.id()))
                .isEqualTo(555L);
    }

    @Test
    void rejections() throws Exception {
        String token = operatorToken();
        Rec rec = activeRecord(3);

        JsonNode res = review(rec.id(), 2, "x", null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("settleExclude 只能是 1 不计费 / 0 恢复计费");
        assertCode(review(rec.id(), null, "x", null, token), ErrorCode.PARAM);

        res = review(rec.id(), 1, null, null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("标记不计费须填写原因");
        res = review(rec.id(), 1, "   ", null, token);
        assertCode(res, ErrorCode.PARAM);
        res = review(rec.id(), 1, "r".repeat(101), null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("reason");

        res = review(999999L, 1, "x", null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("记录不存在");

        // 已撤销记录
        Rec cancelled = activeRecord(4);
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled.id());
        res = review(cancelled.id(), 1, "x", null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("已撤销记录不能复核");

        // 已结算付款
        Rec paid = activeRecord(5);
        jdbc.update("UPDATE t_verify_record SET statement_id = 9, settle_status = 1 WHERE id = ?", paid.id());
        res = review(paid.id(), 1, "x", null, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("该记录已结算付款，不可复核");

        // 财务不能复核；无 token
        assertCode(review(rec.id(), 1, "x", null, financeToken()), ErrorCode.FORBIDDEN);
        assertCode(review(rec.id(), 1, "x", null, null), ErrorCode.UNAUTHORIZED);
        // 超管可以
        assertThat(data(review(rec.id(), 1, "超管标记", null, superAdminToken())).get("ok").asBoolean()).isTrue();

        // 被拒的那些都没改
        assertThat(((Number) row(rec.id()).get("settle_exclude")).intValue()).isEqualTo(1);
        assertThat(((Number) row(cancelled.id()).get("settle_exclude")).intValue()).isZero();
        assertThat(((Number) row(paid.id()).get("settle_exclude")).intValue()).isZero();
    }

    @Test
    void excludedRecordKeepsCountOnCardAndIsNotDeleted() throws Exception {
        Rec rec = activeRecord(6);
        review(rec.id(), 1, "异常", null, operatorToken());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_verify_record WHERE id = ?", Integer.class, rec.id()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT card_id FROM t_verify_record WHERE id = ?", Long.class, rec.id()))
                .isEqualTo(rec.cardId());
    }
}
