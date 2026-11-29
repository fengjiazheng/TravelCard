package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #66 学生证待审列表、#67 批量审核（文档 7.3.10）。B5。 */
class AdminHolderVerifyApiTest extends TradeCardTestBase {

    /** 造一张「已实名、审核中」的学生卡，返回 holderId。 */
    private long verifyingHolder(String user, String mobile) throws Exception {
        long userId = userId(user);
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(cardId, userId, openid,
                new cn.yqcard.card.service.HolderService.RealnameCmd("学生甲", newIdCard(), mobile));
        return card(cardId).getHolderId();
    }

    private long cardOf(long holderId) {
        return jdbc.queryForObject("SELECT id FROM t_card WHERE holder_id = ?", Long.class, holderId);
    }

    @Test
    void listOnlyPendingWithImages() throws Exception {
        String admin = adminLogin("ops01");
        long holderId = verifyingHolder("hv-list-" + tag(), "13905000001");
        long cardId = cardOf(holderId);
        // 上传两张照片
        jdbc.update("UPDATE t_card_holder SET verify_img = '/files/a.jpg,/files/b.jpg' WHERE id = ?", holderId);
        // 已通过的持卡人不应出现在待审列表
        long passedHolder = verifyingHolder("hv-passed-" + tag(), "13905000002");
        jdbc.update("UPDATE t_card_holder SET verify_status = 1 WHERE id = ?", passedHolder);
        jdbc.update("UPDATE t_card SET status = 1 WHERE id = ?", cardOf(passedHolder));

        JsonNode page = data(get("/api/v1/admin/holders/verify", admin));
        JsonNode mine = null;
        for (JsonNode n : page.get("list")) {
            if (n.get("holderId").asLong() == holderId) {
                mine = n;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(page.findValuesAsText("verifyStatus")).containsOnly("0");
        assertThat(mine.get("holderMask").asText()).isEqualTo("学 *");
        assertThat(mine.get("idCardTail").asText()).hasSize(4);
        assertThat(mine.get("holderType").asInt()).isEqualTo(1);
        assertThat(mine.get("verifyStatusName").asText()).isEqualTo("待审核");
        assertThat(mine.get("verifyImgUrl")).hasSize(2);
        assertThat(mine.get("verifyImgUrl").get(0).asText()).isEqualTo("/files/a.jpg");
        assertThat(mine.hasNonNull("verifyTime")).isFalse();
        assertThat(mine.get("submitTime").asText()).isNotBlank();
        assertThat(mine.get("cardId").asLong()).isEqualTo(cardId);
        assertThat(mine.get("cardNoTail").asText()).hasSize(4);
        assertThat(mine.get("cardStatus").asInt()).isEqualTo(CardStatus.VERIFYING);
        assertThat(page.toString()).doesNotContain("学生甲").doesNotContain("13905000001");
        // verifyStatus=1 只列出已通过的
        JsonNode passed = data(get("/api/v1/admin/holders/verify?verifyStatus=1", admin));
        assertThat(passed.get("list").findValuesAsText("holderId")).contains(String.valueOf(passedHolder))
                .doesNotContain(String.valueOf(holderId));
        assertThat(passed.get("list").findValuesAsText("verifyStatus")).containsOnly("1");
        // 待审列表里不出现已通过的
        assertThat(data(get("/api/v1/admin/holders/verify", admin)).get("list").findValuesAsText("holderId"))
                .doesNotContain(String.valueOf(passedHolder));
    }

    @Test
    void batchPassRejectAndPartialFailure() throws Exception {
        String admin = adminLogin("ops01");
        long a = verifyingHolder("hv-batch-a-" + tag(), "13905000011");
        long b = verifyingHolder("hv-batch-b-" + tag(), "13905000012");
        long c = verifyingHolder("hv-batch-c-" + tag(), "13905000013");

        JsonNode pass = data(post("/api/v1/admin/holders/verify/batch",
                Map.of("holderIds", List.of(a, 99999999L), "action", "pass"), admin));
        assertThat(pass.get("success").asInt()).isEqualTo(1);
        assertThat(pass.get("failed")).hasSize(1);
        assertThat(pass.get("failed").get(0).get("holderId").asLong()).isEqualTo(99999999L);
        assertThat(pass.get("failed").get(0).get("reason").asText()).isEqualTo("持卡人不存在");
        assertThat(card(cardOf(a)).getStatus()).isEqualTo(CardStatus.ACTIVE);

        // 驳回不带 reason → 1001
        assertCode(post("/api/v1/admin/holders/verify/batch",
                Map.of("holderIds", List.of(b), "action", "reject"), admin), ErrorCode.PARAM);
        assertThat(card(cardOf(b)).getStatus()).isEqualTo(CardStatus.VERIFYING);
        JsonNode reject = data(post("/api/v1/admin/holders/verify/batch",
                Map.of("holderIds", List.of(b, c), "action", "reject", "reason", "模糊不清"), admin));
        assertThat(reject.get("success").asInt()).isEqualTo(2);
        assertThat(reject.get("failed")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT verify_status FROM t_card_holder WHERE id = ?", Integer.class, b))
                .isEqualTo(CardStatus.VERIFY_REJECTED);
        assertThat(card(cardOf(b)).getStatus()).isEqualTo(CardStatus.VERIFYING);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'student_verify_result' AND biz_id = ?",
                Integer.class, String.valueOf(cardOf(b)))).isEqualTo(2);
        // 再通过已处理的 → failed
        JsonNode again = data(post("/api/v1/admin/holders/verify/batch",
                Map.of("holderIds", List.of(b), "action", "pass"), admin));
        assertThat(again.get("success").asInt()).isZero();
        assertThat(again.get("failed").get(0).get("reason").asText()).isEqualTo("该申请已处理");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_pass' AND target_id = ?",
                Integer.class, String.valueOf(a))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_reject' AND target_id = ?",
                Integer.class, String.valueOf(b))).isEqualTo(1);
    }

    @Test
    void validationAndRoles() throws Exception {
        String admin = adminLogin("ops01");
        assertThat(msg(post("/api/v1/admin/holders/verify/batch", Map.of("action", "pass"), admin))).contains("holderIds");
        assertThat(msg(post("/api/v1/admin/holders/verify/batch", Map.of("holderIds", List.of(1L), "action", "nope"), admin)))
                .contains("action");
        assertCode(post("/api/v1/admin/holders/verify/batch", Map.of("holderIds", List.of(1L), "action", "pass"), null),
                ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/holders/verify", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/holders/verify", adminLogin("fin01")), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/holders/verify/batch", Map.of("holderIds", List.of(1L), "action", "pass"),
                adminLogin("fin01")), ErrorCode.FORBIDDEN);
        assertThat(data(get("/api/v1/admin/holders/verify", adminLogin("admin"))).get("list")).isNotNull();
    }
}
