package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #64 后台卡列表 / 指标卡、#65 卡操作（冻结 / 解冻 / 延期 / 补发 / 换绑）：角色、乐观锁、卡号只给后 4 位。B4。 */
class AdminCardApiTest extends TradeCardTestBase {

    private JsonNode find(JsonNode list, long cardId) {
        for (JsonNode n : list) {
            if (n.get("cardId").asLong() == cardId) {
                return n;
            }
        }
        return null;
    }

    @Test
    void listFiltersAndMasksCardNo() throws Exception {
        String admin = adminLogin("ops01");
        long userId = userId("ac-list-" + tag());
        String id = newIdCard();
        long active = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "后台列表", id, "13904000001");
        long frozen = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "后台列表", newIdCard(), "13904000002");
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", frozen);
        long pending = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);

        JsonNode page = data(get("/api/v1/admin/cards?pageSize=100", admin));
        JsonNode mine = find(page.get("list"), active);
        assertThat(mine).isNotNull();
        String fullNo = card(active).getCardNo();
        assertThat(mine.get("cardNoTail").asText()).isEqualTo(fullNo.substring(fullNo.length() - 4)).hasSize(4);
        assertThat(page.toString()).doesNotContain(fullNo).doesNotContain(id).doesNotContain("13904000001")
                .doesNotContain("后台列表");
        assertThat(mine.get("holderMask").asText()).isEqualTo("后 *");
        assertThat(mine.get("idCardTail").asText()).isEqualTo(id.substring(14));
        assertThat(mine.get("mobileTail").asText()).isEqualTo("0001");
        assertThat(mine.get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
        assertThat(mine.get("statusName").asText()).isEqualTo("有效");
        assertThat(mine.get("channelName").asText()).isEqualTo("市民");
        assertThat(mine.get("startDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().toString());
        assertThat(mine.get("version").asInt()).isEqualTo(1);

        // 筛选：卡号（完整或尾号）/ 状态 / 手机尾号 / 证件尾号 / 渠道 / 激活日期
        assertThat(data(get("/api/v1/admin/cards?cardNo=" + fullNo, admin)).get("total").asLong()).isEqualTo(1);
        assertThat(find(data(get("/api/v1/admin/cards?cardNo=" + fullNo.substring(8), admin)).get("list"), active)).isNotNull();
        assertThat(data(get("/api/v1/admin/cards?status=3&cardNo=" + fullNo.substring(8), admin)).get("total").asLong()).isZero();
        assertThat(data(get("/api/v1/admin/cards?status=3", admin)).get("list").findValuesAsText("statusName"))
                .containsOnly("已冻结");
        assertThat(data(get("/api/v1/admin/cards?mobileTail=0001&cardNo=" + fullNo.substring(8), admin)).get("total").asLong())
                .isEqualTo(1);
        assertThat(data(get("/api/v1/admin/cards?idCardTail=" + id.substring(14), admin)).get("total").asLong()).isEqualTo(1);
        assertThat(find(data(get("/api/v1/admin/cards?channelType=3", admin)).get("list"), pending)).isNotNull();
        assertThat(data(get("/api/v1/admin/cards?channelType=3&status=0", admin)).get("list").findValuesAsText("statusName"))
                .containsOnly("待实名");
        assertThat(data(get("/api/v1/admin/cards?startDateFrom=" + cn.yqcard.common.Yq.today() + "&cardNo="
                + fullNo.substring(8), admin)).get("total").asLong()).isEqualTo(1);
        assertThat(data(get("/api/v1/admin/cards?startDateTo=" + cn.yqcard.common.Yq.today().minusDays(1) + "&cardNo="
                + fullNo.substring(8), admin)).get("total").asLong()).isZero();
        assertThat(data(get("/api/v1/admin/cards?cardNo=YQ9999", admin)).get("list")).isEmpty();
    }

    @Test
    void kpiCountsBySameFiltersWithoutStatus() throws Exception {
        String admin = adminLogin("ops01");
        String tail = String.format("%04d", Math.floorMod(System.nanoTime(), 10000));
        long userId = userId("ac-kpi-" + tag());
        // 让 4 张卡共享一个手机尾号，便于按 mobileTail 过滤后只看这 4 张
        String mobileA = "1390401" + tail;
        String mobileB = "1390402" + tail;
        long active = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "指标卡", newIdCard(), mobileA);
        long frozen = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "指标卡", newIdCard(), mobileB);
        long refunded = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "指标卡", newIdCard(), "1390403" + tail);
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", frozen);
        jdbc.update("UPDATE t_card SET status = 4 WHERE id = ?", refunded);
        // 待实名的卡没有手机尾号（未实名），只能通过卡号 / 状态筛选，这里用状态维度验证 kpi 不随 status 变化
        JsonNode all = data(get("/api/v1/admin/cards?mobileTail=" + tail, admin));
        assertThat(all.get("kpi").get("active").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(all.get("kpi").get("frozen").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(all.get("kpi").get("refunded").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode onlyFrozen = data(get("/api/v1/admin/cards?mobileTail=" + tail + "&status=3", admin));
        assertThat(onlyFrozen.get("list")).hasSize(1);
        assertThat(onlyFrozen.get("list").get(0).get("cardId").asLong()).isEqualTo(frozen);
        assertThat(onlyFrozen.get("kpi")).isEqualTo(all.get("kpi")); // kpi 不受 status 影响
        assertThat(onlyFrozen.get("total").asLong()).isEqualTo(1);
        assertThat(all.get("total").asLong()).isEqualTo(3);
        assertThat(find(all.get("list"), active)).isNotNull();
    }

    @Test
    void cardActions() throws Exception {
        String ops = adminLogin("ops01");
        long userId = userId("ac-action-" + tag());
        String id = newIdCard();
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "操作", id, "13904000101");

        // 冻结 → newStatus 3
        JsonNode frozen = data(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "freeze", "reason", "风险", "version", 1), ops));
        assertThat(frozen.get("ok").asBoolean()).isTrue();
        assertThat(frozen.get("newStatus").asInt()).isEqualTo(CardStatus.FROZEN);
        assertThat(card(cardId).getFreezeReason()).isEqualTo("风险");
        // 版本不符 → 1001
        JsonNode stale = post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "unfreeze", "reason", "x", "version", 1), ops);
        assertCode(stale, ErrorCode.PARAM);
        assertThat(msg(stale)).isEqualTo("数据已变更，请刷新后重试");
        // 解冻 → 1
        assertThat(data(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "unfreeze", "reason", "核实", "version", 2), ops)).get("newStatus").asInt())
                .isEqualTo(CardStatus.ACTIVE);
        // 延期 +30 天
        java.time.LocalDate before = card(cardId).getExpireDate();
        assertThat(data(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "extend", "days", 30, "reason", "补偿", "version", 3), ops)).get("ok").asBoolean()).isTrue();
        assertThat(card(cardId).getExpireDate()).isEqualTo(before.plusDays(30));
        assertCode(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "extend", "reason", "补偿", "version", 4), ops), ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "extend", "days", 400, "reason", "补偿", "version", 4), ops), ErrorCode.PARAM);
        // 补发 → newCardId
        JsonNode reissued = data(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "reissue", "reason", "手机丢失", "version", 4), ops));
        long newCardId = reissued.get("newCardId").asLong();
        assertThat(newCardId).isPositive().isNotEqualTo(cardId);
        assertThat(reissued.get("newCardNoTail").asText()).hasSize(4);
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VOID);
        assertThat(card(newCardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        // 换绑：新持卡人已有 2 张 → 4001
        long other = userId("ac-action-other-" + tag());
        String newId = newIdCard();
        newActiveCard(other, CardStatus.CHANNEL_CITIZEN, "新主", newId, "13904000102");
        newActiveCard(other, CardStatus.CHANNEL_CITIZEN, "新主", newId, "13904000103");
        assertCode(post("/api/v1/admin/cards/" + newCardId + "/action", Map.of("action", "rebind", "reason", "换绑",
                "version", 0, "newHolder", Map.of("realName", "新主", "idCardNo", newId, "mobile", "13904000104")), ops),
                ErrorCode.REALNAME_LIMIT);
        // 换绑成功
        String thirdId = newIdCard();
        data(post("/api/v1/admin/cards/" + newCardId + "/action", Map.of("action", "rebind", "reason", "换绑",
                "version", 0, "newHolder", Map.of("realName", "第三人", "idCardNo", thirdId, "mobile", "13904000105")), ops));
        assertThat(card(newCardId).getHolderId()).isNotNull();
        assertThat(crypto.decrypt(jdbc.queryForObject("SELECT real_name FROM t_card_holder WHERE id = ?",
                String.class, card(newCardId).getHolderId()))).isEqualTo("第三人");
        // 审计齐全；入参明文不进审计
        String audits = jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT(IFNULL(before_json, ''), IFNULL(after_json, ''), "
                + "IFNULL(summary, ''))) FROM t_audit_log WHERE target_type = 'card' AND target_id IN (?, ?)",
                String.class, cardId, newCardId);
        for (String action : new String[]{"freeze", "unfreeze", "extend", "reissue", "rebind"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = ? AND target_type = 'card' "
                    + "AND target_id IN (?, ?)", Integer.class, action, cardId, newCardId)).isEqualTo(1);
        }
        assertThat(audits).doesNotContain(thirdId).doesNotContain("13904000105").doesNotContain("第三人");
        // 参数校验
        assertThat(msg(post("/api/v1/admin/cards/" + newCardId + "/action", Map.of("reason", "x", "version", 1), ops)))
                .contains("action");
        assertThat(msg(post("/api/v1/admin/cards/" + newCardId + "/action", Map.of("action", "freeze", "version", 1), ops)))
                .contains("reason");
        assertThat(msg(post("/api/v1/admin/cards/" + newCardId + "/action", Map.of("action", "freeze", "reason", "x"), ops)))
                .contains("version");
        assertThat(msg(post("/api/v1/admin/cards/" + newCardId + "/action",
                Map.of("action", "rebind", "reason", "x", "version", 1), ops))).contains("newHolder");
        assertThat(msg(post("/api/v1/admin/cards/" + newCardId + "/action",
                Map.of("action", "destroy", "reason", "x", "version", 1), ops))).contains("action");
    }

    @Test
    void rolesAndLogin() throws Exception {
        long userId = userId("ac-role-" + tag());
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        assertCode(get("/api/v1/admin/cards", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/cards", userToken("ac-user-" + tag())), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/cards", adminLogin("fin01")), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/cards/" + cardId + "/action",
                Map.of("action", "freeze", "reason", "x", "version", 0), adminLogin("fin01")), ErrorCode.FORBIDDEN);
        // 超管恒通过
        assertThat(data(get("/api/v1/admin/cards?pageSize=1", adminLogin("admin"))).get("list")).hasSize(1);
        assertThat(data(get("/api/v1/admin/cards?pageSize=1&pageNo=2", adminLogin("admin"))).get("pageNo").asLong()).isEqualTo(2);
    }
}
