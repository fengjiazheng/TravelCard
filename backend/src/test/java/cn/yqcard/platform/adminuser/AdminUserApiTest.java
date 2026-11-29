package cn.yqcard.platform.adminuser;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.platform.admin.AdminUserEntity;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台账号（接口 #96 / #97，文档 4.4 B12）：仅超管；新增 / 编辑写审计；停用后旧 token 失效。 */
class AdminUserApiTest extends IntegrationTestBase {

    private static final String BASE = "/api/v1/admin/users";

    private static JsonNode user(JsonNode list, String account) {
        for (JsonNode node : list) {
            if (account.equals(node.get("account").asText())) {
                return node;
            }
        }
        throw new AssertionError("账号列表里没有 " + account + "：" + list);
    }

    @Test
    void bothEndpointsRequireSuperAdmin() throws Exception {
        assertCode(get(BASE, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, userToken("not-admin")), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(get(BASE, adminLogin("fin01")), ErrorCode.FORBIDDEN);
        Map<String, Object> body = Map.of("name", "x", "account", "ops09", "roleCode", "OPERATOR", "status", 1);
        assertCode(post(BASE, body, adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(post(BASE, body, adminLogin("fin01")), ErrorCode.FORBIDDEN);
    }

    @Test
    void pageListsBootstrapAccountsWithoutPasswordHash() throws Exception {
        JsonNode page = data(get(BASE + "?pageSize=2", adminLogin("admin")));
        assertThat(page.get("total").asInt()).isEqualTo(3);
        assertThat(page.get("list")).hasSize(2);
        JsonNode all = data(get(BASE, adminLogin("admin")));
        JsonNode ops = user(all.get("list"), "ops01");
        assertThat(ops.get("roleCode").asText()).isEqualTo("OPERATOR");
        assertThat(ops.get("roleName").asText()).isEqualTo("运营专员");
        assertThat(ops.get("status").asInt()).isEqualTo(1);
        assertThat(ops.has("pwdHash")).isFalse();
        assertThat(ops.has("failCount")).isFalse();
        assertThat(user(all.get("list"), "fin01").get("roleName").asText()).isEqualTo("财务");
        assertThat(user(all.get("list"), "admin").get("roleName").asText()).isEqualTo("超级管理员");
        assertThat(user(all.get("list"), "admin").get("lastLoginTime").asText()).isNotBlank();
    }

    @Test
    void createReturnsInitialPasswordOnceAndAccountCanLogIn() throws Exception {
        String admin = adminLogin("admin");

        JsonNode created = data(post(BASE, Map.of("name", "新运营", "account", "ops02", "roleCode", "OPERATOR",
                "status", 1), admin));

        assertThat(created.get("ok").asBoolean()).isTrue();
        String initialPassword = created.get("initialPassword").asText();
        assertThat(initialPassword).hasSize(10).doesNotContainAnyWhitespaces();
        assertThat(initialPassword).matches("[A-Za-z0-9]+");
        long id = created.get("id").asLong();
        JsonNode ops = user(data(get(BASE, admin)).get("list"), "ops02");
        assertThat(ops.get("id").asLong()).isEqualTo(id);
        assertThat(ops.get("name").asText()).isEqualTo("新运营");
        // 初始密码可直接登录，之后请自行修改
        JsonNode login = post("/api/v1/admin/auth/login", Map.of("account", "ops02", "password", initialPassword), null);
        assertThat(login.get("code").asInt()).isZero();
        assertThat(login.get("data").get("roleCode").asText()).isEqualTo("OPERATOR");
        // 新增账号写审计（启动时建默认账号也写了 account_create，按对象 id 区分）
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'account_create' AND target_id = ?", Integer.class,
                String.valueOf(id))).isEqualTo(1);

        // 指定密码、停用状态也能建
        JsonNode explicit = data(post(BASE, Map.of("name", "财务二", "account", "fin02", "roleCode", "FINANCE",
                "status", 0, "password", "fin002026"), admin));
        assertThat(explicit.has("initialPassword")).isFalse();
        AdminUserEntity fin02 = adminUserService.find("fin02");
        assertThat(fin02.getStatus()).isZero();

        // 校验：账号重复 / 非法角色 / 缺字段 / 密码过短
        assertCode(post(BASE, Map.of("name", "重复", "account", "ops02", "roleCode", "OPERATOR", "status", 1), admin),
                ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("name", "角色", "account", "ops03", "roleCode", "BOSS", "status", 1), admin),
                ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("name", "缺角色", "account", "ops03", "status", 1), admin), ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("name", "缺状态", "account", "ops03", "roleCode", "OPERATOR"), admin), ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("name", "短密码", "account", "ops03", "roleCode", "OPERATOR", "status", 1,
                "password", "123"), admin), ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("name", "坏账号", "account", "a b", "roleCode", "OPERATOR", "status", 1), admin),
                ErrorCode.PARAM);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_admin_user", Integer.class)).isEqualTo(5);
    }

    @Test
    void editUpdatesFieldsDisablesTokensAndProtectsLastSuperAdmin() throws Exception {
        String admin = adminLogin("admin");
        AdminUserEntity target = adminUserService.create("运营二", "ops02", "init-pwd-1", AdminUserService.ROLE_OPERATOR);
        // 用 ops02 登录拿到的 token，停用后必须失效
        String oldToken = data(post("/api/v1/admin/auth/login",
                Map.of("account", "ops02", "password", "init-pwd-1"), null)).get("token").asText();
        assertThat(data(get("/api/v1/admin/auth/me", oldToken)).get("account").asText()).isEqualTo("ops02");

        // 编辑：改姓名、角色、状态、账号
        JsonNode edited = data(post(BASE, Map.of("id", target.getId(), "name", "财务二", "account", "fin02",
                "roleCode", "FINANCE", "status", 1), admin));
        assertThat(edited.get("ok").asBoolean()).isTrue();
        assertThat(edited.get("id").asLong()).isEqualTo(target.getId());
        AdminUserEntity saved = adminUserService.find("fin02");
        assertThat(saved.getName()).isEqualTo("财务二");
        assertThat(saved.getRoleCode()).isEqualTo("FINANCE");
        assertThat(adminUserService.find("ops02")).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'account_update' AND target_id = ?", Integer.class,
                String.valueOf(target.getId()))).isEqualTo(2);

        // 停用：旧 token 失效，不能再登录
        data(post(BASE, Map.of("id", target.getId(), "name", "财务二", "account", "fin02", "roleCode", "FINANCE",
                "status", 0), admin));
        assertCode(get("/api/v1/admin/auth/me", oldToken), ErrorCode.UNAUTHORIZED);
        JsonNode login = post("/api/v1/admin/auth/login", Map.of("account", "fin02", "password", "init-pwd-1"), null);
        assertThat(login.get("code").asInt()).isEqualTo(ErrorCode.FORBIDDEN.code());

        // 校验：账号改成已存在的 → 1001；缺字段 → 1001
        assertCode(post(BASE, Map.of("id", target.getId(), "name", "财务二", "account", "ops01", "roleCode", "FINANCE",
                "status", 1), admin), ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("id", target.getId(), "name", "财务二", "account", "fin02", "status", 1), admin),
                ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("id", 999999L, "name", "x", "account", "fin09", "roleCode", "FINANCE", "status", 1),
                admin), ErrorCode.PARAM);

        // 最后一个启用的超管不能停用或降级
        long adminId = adminUserService.find("admin").getId();
        assertCode(post(BASE, Map.of("id", adminId, "name", "超管", "account", "admin", "roleCode", "OPERATOR",
                "status", 1), admin), ErrorCode.PARAM);
        assertCode(post(BASE, Map.of("id", adminId, "name", "超管", "account", "admin", "roleCode", "SUPER_ADMIN",
                "status", 0), admin), ErrorCode.PARAM);
        assertThat(adminUserService.find("admin").getStatus()).isEqualTo(1);
        assertThat(adminUserService.find("admin").getRoleCode()).isEqualTo("SUPER_ADMIN");

        // 有第二个启用的超管时就可以降级
        AdminUserEntity another = adminUserService.create("超管二", "admin2", "init-pwd-2", AdminUserService.ROLE_SUPER_ADMIN);
        assertThat(data(post(BASE, Map.of("id", another.getId(), "name", "超管二", "account", "admin2",
                "roleCode", "SUPER_ADMIN", "status", 1), admin)).get("ok").asBoolean()).isTrue();
        List<Map<String, Object>> names = jdbc.queryForList("SELECT name FROM t_admin_user ORDER BY id");
        assertThat(names.stream().map(row -> row.get("name").toString())).contains("超管二", "财务二");
    }
}
