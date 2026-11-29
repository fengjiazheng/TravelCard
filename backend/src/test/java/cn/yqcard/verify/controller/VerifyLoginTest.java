package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 核销端登录 #23（文档 4.2 V1、9.3 用例 #27 的登录部分）：初始密码登录、2005 / 锁定 / 停用 2002。 */
class VerifyLoginTest extends VerifyTestBase {

    /** 用 #74 建账号，返回 {id, initialPassword}。 */
    private JsonNode createAccount(String account, long merchantId, int role) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("account", account);
        body.put("realName", "检票员" + account);
        body.put("merchantId", merchantId);
        body.put("role", role);
        return data(post("/api/v1/admin/verify-accounts", body, operatorToken()));
    }

    private JsonNode login(String account, String password) throws Exception {
        return post("/api/v1/verify/login", Map.of("account", account, "password", password), null);
    }

    @Test
    void loginWithInitialPasswordWithoutAuthorizationHeader() throws Exception {
        String account = uniqueAccount();
        JsonNode created = createAccount(account, 1L, 1);
        long accountId = created.get("id").asLong();
        String initialPassword = created.get("initialPassword").asText();

        JsonNode data = data(login(account, initialPassword));
        assertThat(data.get("token").asText()).isNotBlank();
        assertThat(data.get("expiresIn").asLong()).isEqualTo(12 * 3600L);
        assertThat(data.get("accountId").asLong()).isEqualTo(accountId);
        assertThat(data.get("merchantId").asLong()).isEqualTo(1L);
        assertThat(data.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(data.get("role").asInt()).isEqualTo(1);
        assertThat(data.get("roleName").asText()).isEqualTo("检票员");
        assertThat(data.get("realName").asText()).isEqualTo("检票员" + account);
        assertThat(data.get("mustChangePwd").asBoolean()).isTrue();
        assertThat(data.toString()).doesNotContain("pwdHash").doesNotContain(initialPassword);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_verify_account WHERE id = ?", accountId);
        assertThat(row.get("last_login_time")).isNotNull();
        assertThat(row.get("last_login_ip")).isEqualTo("127.0.0.1");
        assertThat(((Number) row.get("fail_count")).intValue()).isZero();
    }

    @Test
    void managerGetsManagerRole() throws Exception {
        String account = uniqueAccount();
        JsonNode created = createAccount(account, 2L, 2);
        JsonNode data = data(login(account, created.get("initialPassword").asText()));
        assertThat(data.get("role").asInt()).isEqualTo(2);
        assertThat(data.get("roleName").asText()).isEqualTo("景区管理员");
        assertThat(data.get("merchantName").asText()).isEqualTo("藏山景区");
    }

    @Test
    void wrongPasswordOrUnknownAccountGivesSameMessage() throws Exception {
        String account = uniqueAccount();
        createAccount(account, 1L, 1);
        JsonNode wrong = login(account, "Wrong1234");
        assertCode(wrong, ErrorCode.BAD_CREDENTIALS);
        assertThat(msg(wrong)).isEqualTo("账号或密码错误");

        JsonNode unknown = login(uniqueAccount(), "Whatever1");
        assertCode(unknown, ErrorCode.BAD_CREDENTIALS);
        assertThat(msg(unknown)).isEqualTo("账号或密码错误");

        JsonNode blank = post("/api/v1/verify/login", Map.of("account", "", "password", "x"), null);
        assertCode(blank, ErrorCode.PARAM);
    }

    @Test
    void disabledAccountIsForbidden() throws Exception {
        String account = uniqueAccount();
        JsonNode created = createAccount(account, 1L, 1);
        String initialPassword = created.get("initialPassword").asText();
        assertThat(code(login(account, initialPassword))).isZero();

        post("/api/v1/admin/verify-accounts/" + created.get("id").asLong() + "/action", Map.of("action", "disable"),
                operatorToken());
        JsonNode res = login(account, initialPassword);
        assertCode(res, ErrorCode.FORBIDDEN);
        assertThat(msg(res)).isEqualTo("无权限（账号已停用，请联系运营）");
    }

    @Test
    void accountIsLockedAfterTooManyFailures() throws Exception {
        String account = uniqueAccount();
        JsonNode created = createAccount(account, 1L, 1);
        long accountId = created.get("id").asLong();
        String initialPassword = created.get("initialPassword").asText();
        int limit = paramService.getInt("account.lock_fail_count");

        for (int i = 1; i < limit; i++) {
            assertCode(login(account, "Wrong1234"), ErrorCode.BAD_CREDENTIALS);
            assertThat(jdbc.queryForObject("SELECT fail_count FROM t_verify_account WHERE id = ?", Integer.class,
                    accountId)).isEqualTo(i);
        }
        // 第 limit 次：锁定
        assertCode(login(account, "Wrong1234"), ErrorCode.BAD_CREDENTIALS);
        assertThat(jdbc.queryForObject("SELECT fail_count FROM t_verify_account WHERE id = ?", Integer.class,
                accountId)).isZero();
        assertThat(jdbc.queryForObject("SELECT lock_until FROM t_verify_account WHERE id = ?", java.time.LocalDateTime.class,
                accountId)).isNotNull();

        // 锁定期间用正确密码也登不了，提示剩余分钟
        JsonNode locked = login(account, initialPassword);
        assertCode(locked, ErrorCode.BAD_CREDENTIALS);
        assertThat(msg(locked)).startsWith("账号或密码错误（账号已锁定，请 ").endsWith(" 分钟后再试）");

        int minutes = paramService.getInt("account.lock_minutes");
        assertThat(msg(locked)).contains("请 " + minutes + " 分钟后再试");
    }

    @Test
    void successResetsFailureCount() throws Exception {
        String account = uniqueAccount();
        JsonNode created = createAccount(account, 1L, 1);
        long accountId = created.get("id").asLong();
        assertCode(login(account, "Wrong1234"), ErrorCode.BAD_CREDENTIALS);
        assertThat(jdbc.queryForObject("SELECT fail_count FROM t_verify_account WHERE id = ?", Integer.class, accountId))
                .isEqualTo(1);

        assertThat(code(login(account, created.get("initialPassword").asText()))).isZero();
        assertThat(jdbc.queryForObject("SELECT fail_count FROM t_verify_account WHERE id = ?", Integer.class, accountId))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT lock_until FROM t_verify_account WHERE id = ?",
                java.time.LocalDateTime.class, accountId)).isNull();
    }
}
