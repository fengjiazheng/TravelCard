package cn.yqcard.platform.adminuser;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.platform.admin.AdminUserEntity;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 后台账号重置密码（第五轮契约 B，文档 4.4 B12）：仅超管；新密码只返回一次且可登录；旧 token / 旧密码失效；写审计。
 *
 * <p>只重置本测试新建的账号：token 版本登记（TokenRevocationRegistry）在进程内、不随测试回滚，
 * 重置启动账号会让同一 JVM 里后续用例的 adminLogin 全部 2001。
 */
class AdminUserResetPasswordApiTest extends IntegrationTestBase {

    private static final String BASE = "/api/v1/admin/users";

    private JsonNode reset(long id, String admin) throws Exception {
        return post(BASE + "/" + id + "/reset-password", null, admin);
    }

    @Test
    void superAdminResetReturnsNewPasswordAndKillsOldToken() throws Exception {
        String admin = adminLogin("admin");
        AdminUserEntity target = adminUserService.create("运营三", "ops03", "old-pass-1", AdminUserService.ROLE_OPERATOR);
        long id = target.getId();
        String oldToken = data(post("/api/v1/admin/auth/login",
                Map.of("account", "ops03", "password", "old-pass-1"), null)).get("token").asText();
        assertThat(data(get("/api/v1/admin/auth/me", oldToken)).get("account").asText()).isEqualTo("ops03");

        JsonNode d = data(reset(id, admin));

        assertThat(d.get("id").asLong()).isEqualTo(id);
        assertThat(d.get("account").asText()).isEqualTo("ops03");
        String password = d.get("password").asText();
        assertThat(password).hasSize(10).matches("[A-Za-z0-9]+").isNotEqualTo("old-pass-1");
        // token 版本 +1：旧 token 失效
        assertThat(jdbc.queryForObject("SELECT token_version FROM t_admin_user WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertCode(get("/api/v1/admin/auth/me", oldToken), ErrorCode.UNAUTHORIZED);
        // 旧密码失效，新密码可登录且角色不变
        assertCode(post("/api/v1/admin/auth/login", Map.of("account", "ops03", "password", "old-pass-1"), null),
                ErrorCode.BAD_CREDENTIALS);
        JsonNode login = data(post("/api/v1/admin/auth/login", Map.of("account", "ops03", "password", password), null));
        assertThat(login.get("account").asText()).isEqualTo("ops03");
        assertThat(login.get("roleCode").asText()).isEqualTo("OPERATOR");
        assertThat(data(get("/api/v1/admin/auth/me", login.get("token").asText())).get("adminId").asLong()).isEqualTo(id);
        // 审计：超管操作、不记密码
        Map<String, Object> audit = jdbc.queryForMap("SELECT * FROM t_audit_log WHERE action = 'account_reset_pwd' "
                + "AND target_type = 'admin_user' AND target_id = ?", String.valueOf(id));
        assertThat(audit.get("operator_name")).isEqualTo("超级管理员");
        assertThat(audit.get("summary")).isEqualTo("重置后台账号密码");
        assertThat(String.valueOf(audit.get("after_json"))).doesNotContain(password);
        // 再重置一次：又是一个新密码，上一个密码随之失效
        String second = data(reset(id, admin)).get("password").asText();
        assertThat(second).hasSize(10).isNotEqualTo(password);
        assertCode(post("/api/v1/admin/auth/login", Map.of("account", "ops03", "password", password), null),
                ErrorCode.BAD_CREDENTIALS);
        assertThat(code(post("/api/v1/admin/auth/login", Map.of("account", "ops03", "password", second), null))).isZero();
        assertThat(jdbc.queryForObject("SELECT token_version FROM t_admin_user WHERE id = ?", Integer.class, id)).isEqualTo(2);
    }

    @Test
    void onlySuperAdminMayReset() throws Exception {
        AdminUserEntity target = adminUserService.create("运营四", "ops04", "old-pass-2", AdminUserService.ROLE_OPERATOR);
        long id = target.getId();
        assertCode(reset(id, null), ErrorCode.UNAUTHORIZED);
        assertCode(reset(id, userToken("not-admin")), ErrorCode.UNAUTHORIZED);
        assertCode(reset(id, adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(reset(id, adminLogin("fin01")), ErrorCode.FORBIDDEN);
        // 账号不存在 → 1001
        assertThat(msg(reset(99999999L, adminLogin("admin")))).isEqualTo("后台账号不存在");
        // 被拒绝的调用没有改动账号，也没有审计
        assertThat(jdbc.queryForObject("SELECT token_version FROM t_admin_user WHERE id = ?", Integer.class, id)).isZero();
        assertThat(adminUserService.find("ops04")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'account_reset_pwd'",
                Integer.class)).isZero();
    }

    @Test
    void disabledAccountCanBeResetButStaysDisabled() throws Exception {
        String admin = adminLogin("admin");
        AdminUserEntity target = adminUserService.create("停用运营", "ops05", "old-pass-3", AdminUserService.ROLE_OPERATOR);
        adminUserService.update(target.getId(), null, null, 0);

        String password = data(reset(target.getId(), admin)).get("password").asText();

        AdminUserEntity saved = adminUserService.find("ops05");
        assertThat(saved.getStatus()).isZero();
        assertThat(saved.getTokenVersion()).isEqualTo(2); // 停用 +1，重置 +1
        assertCode(post("/api/v1/admin/auth/login", Map.of("account", "ops05", "password", password), null),
                ErrorCode.FORBIDDEN);
    }
}
