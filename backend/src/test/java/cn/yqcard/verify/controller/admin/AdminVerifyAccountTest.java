package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台核销员账号管理 #73 列表、#74 新增、#75 重置密码 / 停用 / 启用（9.3 用例 #29、#34）。 */
class AdminVerifyAccountTest extends VerifyTestBase {

    @BeforeEach
    void burnLowIds() {
        VerifyFixtures.burnLowAccountIds(jdbc);
    }

    private static Map<String, Object> createBody(String account, long merchantId, int role) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("account", account);
        body.put("realName", "检票员" + account);
        body.put("merchantId", merchantId);
        body.put("role", role);
        return body;
    }

    private JsonNode create(String account, long merchantId, int role) throws Exception {
        return data(post("/api/v1/admin/verify-accounts", createBody(account, merchantId, role), operatorToken()));
    }

    private JsonNode action(long id, String action) throws Exception {
        return post("/api/v1/admin/verify-accounts/" + id + "/action", Map.of("action", action), operatorToken());
    }

    private JsonNode login(String account, String password) throws Exception {
        return post("/api/v1/verify/login", Map.of("account", account, "password", password), null);
    }

    @Test
    void rolesAreEnforced() throws Exception {
        String fin = financeToken();
        assertCode(get("/api/v1/admin/verify-accounts", fin), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/verify-accounts", createBody(uniqueAccount(), 1L, 1), fin), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/verify-accounts/1/action", Map.of("action", "disable"), fin), ErrorCode.FORBIDDEN);

        assertCode(get("/api/v1/admin/verify-accounts", null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/admin/verify-accounts", createBody(uniqueAccount(), 1L, 1), userToken("acc")),
                ErrorCode.UNAUTHORIZED);

        assertThat(code(get("/api/v1/admin/verify-accounts", operatorToken()))).isZero();
        assertThat(code(get("/api/v1/admin/verify-accounts", superAdminToken()))).isZero();
    }

    @Test
    void createGeneratesOneTimeInitialPassword() throws Exception {
        String account = uniqueAccount();
        JsonNode created = create(account, 1L, 1);
        long id = created.get("id").asLong();
        String initialPassword = created.get("initialPassword").asText();
        assertThat(initialPassword).matches("^[A-Za-z0-9]{8}$");
        assertThat(initialPassword).matches(".*[A-Za-z].*").matches(".*\\d.*");
        assertThat(initialPassword).doesNotMatch(".*[0OIl1].*");
        assertThat(created.toString()).doesNotContain("pwdHash");

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_verify_account WHERE id = ?", id);
        assertThat(row.get("account")).isEqualTo(account);
        assertThat(row.get("real_name")).isEqualTo("检票员" + account);
        assertThat(((Number) row.get("merchant_id")).longValue()).isEqualTo(1L);
        assertThat(((Number) row.get("role")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("pwd_changed")).intValue()).isZero();
        assertThat(((Number) row.get("token_version")).intValue()).isZero();
        assertThat((String) row.get("pwd_hash")).startsWith("$2").isNotEqualTo(initialPassword);
        Long opsId = jdbc.queryForObject("SELECT id FROM t_admin_user WHERE account = 'ops01'", Long.class);
        assertThat(((Number) row.get("create_by")).longValue()).isEqualTo(opsId);

        // 初始密码能登录，且必须改密
        JsonNode login = login(account, initialPassword);
        assertThat(code(login)).isZero();
        assertThat(data(login).get("mustChangePwd").asBoolean()).isTrue();

        // 审计含账号信息，不含密码
        String after = jdbc.queryForObject("SELECT after_json FROM t_audit_log WHERE action = 'verify_account_create'"
                + " AND target_id = ?", String.class, String.valueOf(id));
        assertThat(after).contains(account).contains("merchantId").doesNotContain(initialPassword).doesNotContain("$2");
    }

    @Test
    void createRejectsInvalidInput() throws Exception {
        String account = uniqueAccount();
        create(account, 1L, 1);
        int before = verifyAccountMapper.selectCount(null).intValue();

        JsonNode dup = post("/api/v1/admin/verify-accounts", createBody(account, 1L, 1), operatorToken());
        assertCode(dup, ErrorCode.PARAM);
        assertThat(msg(dup)).isEqualTo("账号已存在");

        for (String bad : new String[]{"abc", "ab-cd", "ab_cd!", "a".repeat(21), "张三丰四"}) {
            JsonNode res = post("/api/v1/admin/verify-accounts", createBody(bad, 1L, 1), operatorToken());
            assertCode(res, ErrorCode.PARAM);
            assertThat(msg(res)).isEqualTo("账号须为 4~20 位字母或数字");
        }

        assertThat(msg(post("/api/v1/admin/verify-accounts", createBody(uniqueAccount(), 999L, 1), operatorToken())))
                .isEqualTo("景区不存在");
        assertThat(msg(post("/api/v1/admin/verify-accounts", createBody(uniqueAccount(), 1L, 3), operatorToken())))
                .contains("角色");

        Map<String, Object> noName = createBody(uniqueAccount(), 1L, 1);
        noName.remove("realName");
        assertThat(msg(post("/api/v1/admin/verify-accounts", noName, operatorToken()))).contains("realName");

        Map<String, Object> noRole = createBody(uniqueAccount(), 1L, 1);
        noRole.remove("role");
        assertThat(msg(post("/api/v1/admin/verify-accounts", noRole, operatorToken()))).contains("role");

        Map<String, Object> noMerchant = createBody(uniqueAccount(), 1L, 1);
        noMerchant.remove("merchantId");
        assertThat(msg(post("/api/v1/admin/verify-accounts", noMerchant, operatorToken()))).contains("merchantId");

        assertThat(verifyAccountMapper.selectCount(null).intValue()).isEqualTo(before);
    }

    @Test
    void pageListsAndFiltersAccounts() throws Exception {
        String a = uniqueAccount();
        String b = uniqueAccount();
        String c = uniqueAccount();
        long idA = create(a, 1L, 1).get("id").asLong();
        create(b, 1L, 2);
        create(c, 2L, 1);

        String token = operatorToken();
        JsonNode all = data(get("/api/v1/admin/verify-accounts?pageSize=100", token));
        assertThat(all.get("total").asLong()).isGreaterThanOrEqualTo(3);

        JsonNode byMerchant = data(get("/api/v1/admin/verify-accounts?merchantId=1", token));
        assertThat(byMerchant.get("total").asLong()).isEqualTo(2L);
        assertThat(byMerchant.get("list").get(0).get("merchantName").asText()).isEqualTo("娘子关景区");

        JsonNode byRole = data(get("/api/v1/admin/verify-accounts?merchantId=1&role=2", token));
        assertThat(byRole.get("total").asLong()).isEqualTo(1L);
        assertThat(byRole.get("list").get(0).get("account").asText()).isEqualTo(b);
        assertThat(byRole.get("list").get(0).get("roleName").asText()).isEqualTo("景区管理员");
        assertThat(byRole.get("list").get(0).get("pwdChanged").isBoolean()).isTrue();
        assertThat(byRole.get("list").get(0).get("pwdChanged").asBoolean()).isFalse();
        assertThat(byRole.toString()).doesNotContain("pwdHash");

        // 分页 + 按 id 升序
        JsonNode page1 = data(get("/api/v1/admin/verify-accounts?pageSize=2&pageNo=1", token));
        JsonNode page2 = data(get("/api/v1/admin/verify-accounts?pageSize=2&pageNo=2", token));
        assertThat(page1.get("list").size()).isEqualTo(2);
        assertThat(page1.get("pageNo").asLong()).isEqualTo(1L);
        assertThat(page1.get("pageSize").asLong()).isEqualTo(2L);
        List<Long> ids = new ArrayList<>();
        page1.get("list").forEach(n -> ids.add(n.get("id").asLong()));
        page2.get("list").forEach(n -> ids.add(n.get("id").asLong()));
        for (int i = 1; i < ids.size(); i++) {
            assertThat(ids.get(i)).isGreaterThan(ids.get(i - 1));
        }

        // 停用后按 status=0 能筛出来，pwdChanged 为布尔
        action(idA, "disable");
        JsonNode disabled = data(get("/api/v1/admin/verify-accounts?status=0", token));
        assertThat(disabled.get("total").asLong()).isEqualTo(1L);
        assertThat(disabled.get("list").get(0).get("account").asText()).isEqualTo(a);
        assertThat(disabled.get("list").get(0).get("status").asInt()).isZero();
        assertThat(disabled.get("list").get(0).get("createTime").asText()).isNotBlank();
        assertThat(data(get("/api/v1/admin/verify-accounts?status=1&merchantId=2", token)).get("total").asLong())
                .isEqualTo(1L);
    }

    @Test
    void disableEnableResetInvalidateOldTokens() throws Exception {
        JsonNode created = create(uniqueAccount(), 1L, 1);
        long id = created.get("id").asLong();
        String initialPassword = created.get("initialPassword").asText();
        String account = accountOf(id);
        // 用初始密码登录后改密，拿到正常可用的 token
        String token = data(login(account, initialPassword)).get("token").asText();
        assertThat(code(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), token))).isZero();
        token = data(login(account, "GoodPass1")).get("token").asText();
        assertThat(code(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", token))).isEqualTo(ErrorCode.CARD_NOT_FOUND.code());

        // 停用：旧 token 立即 2001，登录 2002
        JsonNode disabled = data(action(id, "disable"));
        assertThat(disabled.get("ok").asBoolean()).isTrue();
        assertThat(disabled.has("initialPassword")).isFalse();
        assertCode(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", token), ErrorCode.UNAUTHORIZED);
        assertCode(login(account, "GoodPass1"), ErrorCode.FORBIDDEN);
        assertThat(jdbc.queryForObject("SELECT status FROM t_verify_account WHERE id = ?", Integer.class, id)).isZero();
        assertThat(VerifyFixtures.auditCount(jdbc, "verify_account_disable", id)).isEqualTo(1);

        // 启用：恢复登录（旧 token 仍失效）
        assertThat(data(action(id, "enable")).get("ok").asBoolean()).isTrue();
        assertCode(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", token), ErrorCode.UNAUTHORIZED);
        JsonNode relogin = login(account, "GoodPass1");
        assertThat(code(relogin)).isZero();
        assertThat(data(relogin).get("mustChangePwd").asBoolean()).isFalse();
        assertThat(VerifyFixtures.auditCount(jdbc, "verify_account_enable", id)).isEqualTo(1);

        // 重置密码：返回新初始密码、需再次改密、旧 token 失效
        String activeToken = data(relogin).get("token").asText();
        JsonNode reset = data(action(id, "reset_pwd"));
        String newInitial = reset.get("initialPassword").asText();
        assertThat(newInitial).matches("^[A-Za-z0-9]{8}$").isNotEqualTo(initialPassword).isNotEqualTo("GoodPass1");
        assertThat(jdbc.queryForObject("SELECT pwd_changed FROM t_verify_account WHERE id = ?", Integer.class, id)).isZero();
        assertCode(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", activeToken), ErrorCode.UNAUTHORIZED);
        assertCode(login(account, "GoodPass1"), ErrorCode.BAD_CREDENTIALS);
        JsonNode first = login(account, newInitial);
        assertThat(code(first)).isZero();
        assertThat(data(first).get("mustChangePwd").asBoolean()).isTrue();
        assertThat(VerifyFixtures.auditCount(jdbc, "verify_account_reset_pwd", id)).isEqualTo(1);

        // 幂等：重复启用 / 停用都返回 ok
        assertThat(data(action(id, "enable")).get("ok").asBoolean()).isTrue();
        assertThat(data(action(id, "disable")).get("ok").asBoolean()).isTrue();
        assertThat(data(action(id, "disable")).get("ok").asBoolean()).isTrue();
    }

    @Test
    void unknownActionOrAccountIsRejected() throws Exception {
        long id = create(uniqueAccount(), 1L, 1).get("id").asLong();
        JsonNode bad = action(id, "foo");
        assertCode(bad, ErrorCode.PARAM);
        assertThat(msg(bad)).contains("reset_pwd / enable / disable");
        JsonNode missing = action(999999L, "disable");
        assertCode(missing, ErrorCode.PARAM);
        assertThat(msg(missing)).isEqualTo("账号不存在");
        JsonNode blank = post("/api/v1/admin/verify-accounts/" + id + "/action", Map.of("action", ""),
                operatorToken());
        assertCode(blank, ErrorCode.PARAM);
    }

    private String accountOf(long id) {
        return jdbc.queryForObject("SELECT account FROM t_verify_account WHERE id = ?", String.class, id);
    }
}
