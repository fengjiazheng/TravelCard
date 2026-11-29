package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 核销端改密 #24（文档 4.2 V1a、9.3 用例 #34）：规则校验、旧 token 立即失效、重新登录后不再强制改密。 */
class VerifyPasswordTest extends VerifyTestBase {

    @BeforeEach
    void burnLowIds() {
        VerifyFixtures.burnLowAccountIds(jdbc);
    }

    /** 建账号并用初始密码登录，返回 [accountId, initialPassword, token]。 */
    private Object[] newAccountWithInitialToken() throws Exception {
        String account = uniqueAccount();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("account", account);
        body.put("realName", "改密员");
        body.put("merchantId", 1L);
        body.put("role", 1);
        JsonNode created = data(post("/api/v1/admin/verify-accounts", body, operatorToken()));
        String initialPassword = created.get("initialPassword").asText();
        String token = data(post("/api/v1/verify/login", Map.of("account", account, "password", initialPassword), null))
                .get("token").asText();
        return new Object[]{created.get("id").asLong(), initialPassword, token};
    }

    private JsonNode change(String token, String newPassword, String confirm) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("newPassword", newPassword);
        if (confirm != null) {
            body.put("confirmPassword", confirm);
        }
        return post("/api/v1/verify/password", body, token);
    }

    @Test
    void passwordRulesAreEnforced() throws Exception {
        Object[] acc = newAccountWithInitialToken();
        String token = (String) acc[2];
        int min = paramService.getInt("account.pwd_min_len");
        int max = paramService.getInt("account.pwd_max_len");

        JsonNode res = change(token, "A1b", null);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("新密码长度须为 " + min + "~" + max + " 位");
        assertCode(change(token, "A1b" + "x".repeat(max), null), ErrorCode.PARAM);
        assertThat(msg(change(token, "Abcdefgh", null))).isEqualTo("新密码须同时包含字母和数字");
        assertThat(msg(change(token, "12345678", null))).isEqualTo("新密码须同时包含字母和数字");
        assertThat(msg(change(token, (String) acc[1], null))).isEqualTo("新密码不能与原密码相同");
        assertThat(msg(change(token, "GoodPass1", "GoodPass2"))).isEqualTo("两次输入的密码不一致");
        assertCode(change(token, "", null), ErrorCode.PARAM);
        // 密码没被改掉
        assertThat(jdbc.queryForObject("SELECT pwd_changed FROM t_verify_account WHERE id = ?", Integer.class, acc[0]))
                .isZero();
    }

    @Test
    void changeInvalidatesOldTokenAndNewLoginSkipsForcePage() throws Exception {
        Object[] acc = newAccountWithInitialToken();
        long accountId = (Long) acc[0];
        String oldPassword = (String) acc[1];
        String oldToken = (String) acc[2];

        JsonNode data = data(change(oldToken, "GoodPass1", "GoodPass1"));
        assertThat(data.get("ok").asBoolean()).isTrue();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_verify_account WHERE id = ?", accountId);
        assertThat(((Number) row.get("pwd_changed")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("token_version")).intValue()).isEqualTo(1);
        assertThat(((String) row.get("pwd_hash"))).startsWith("$2").isNotEqualTo(oldPassword);

        // 旧 token 立即失效
        assertCode(post("/api/v1/verify/password", Map.of("newPassword", "Another12"), oldToken),
                ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/stats", oldToken), ErrorCode.UNAUTHORIZED);

        // 旧密码不能再登录；新密码可以，且不再强制改密
        assertCode(post("/api/v1/verify/login", Map.of("account", row.get("account"), "password", oldPassword), null),
                ErrorCode.BAD_CREDENTIALS);
        JsonNode relogin = data(post("/api/v1/verify/login",
                Map.of("account", row.get("account"), "password", "GoodPass1"), null));
        assertThat(relogin.get("mustChangePwd").asBoolean()).isFalse();

        // 审计有记录，且不含密码明文 / 哈希
        assertThat(VerifyFixtures.auditCount(jdbc, "verify_account_change_pwd", accountId)).isEqualTo(1);
        String after = jdbc.queryForObject("SELECT after_json FROM t_audit_log WHERE action = ? AND target_id = ?",
                String.class, "verify_account_change_pwd", String.valueOf(accountId));
        assertThat(after).contains("pwdChanged").doesNotContain("GoodPass1").doesNotContain("$2");
    }

    @Test
    void confirmMayBeOmitted() throws Exception {
        Object[] acc = newAccountWithInitialToken();
        assertThat(code(change((String) acc[2], "GoodPass1", null))).isZero();
        assertThat(jdbc.queryForObject("SELECT pwd_changed FROM t_verify_account WHERE id = ?", Integer.class, acc[0]))
                .isEqualTo(1);
    }

    @Test
    void requiresVerifyToken() throws Exception {
        assertCode(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), userToken("pwd")),
                ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), operatorToken()),
                ErrorCode.UNAUTHORIZED);
    }
}
