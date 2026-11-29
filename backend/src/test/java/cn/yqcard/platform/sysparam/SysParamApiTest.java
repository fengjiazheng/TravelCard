package cn.yqcard.platform.sysparam;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 全局参数（接口 #93 / #94，文档 4.4 B11）：列表对运营 / 财务开放，修改仅超管且需密码二次确认。 */
class SysParamApiTest extends IntegrationTestBase {

    private static final String BASE = "/api/v1/admin/params";

    /** ParamService 带 60 秒缓存，测试回滚不会让缓存失效：每个用例结束后清一次。 */
    @AfterEach
    void clearParamCache() {
        paramService.listAll();
    }

    private static JsonNode param(JsonNode list, String key) {
        for (JsonNode node : list) {
            if (key.equals(node.get("paramKey").asText())) {
                return node;
            }
        }
        throw new AssertionError("参数列表里没有 " + key);
    }

    @Test
    void listReturnsAllParamsForOpsAndFinance() throws Exception {
        JsonNode list = data(get(BASE, adminLogin("ops01")));
        assertThat(list).hasSize(28);
        JsonNode cap = param(list, "card.cap_amount");
        assertThat(cap.get("paramName").asText()).isEqualTo("单卡年度封顶");
        assertThat(cap.get("paramValue").asText()).isEqualTo("33.30");
        assertThat(cap.get("valueType").asInt()).isEqualTo(1);
        assertThat(cap.get("minValue").asText()).isEqualTo("0.00");
        assertThat(cap.get("maxValue").asText()).isEqualTo("9999.00");
        assertThat(cap.get("description").asText()).contains("封顶");
        JsonNode account = param(list, "pay.company_account");
        assertThat(account.get("valueType").asInt()).isEqualTo(4);
        assertThat(account.get("paramValue").asText()).contains("阳泉文旅卡运营有限公司").contains("中国工商银行");

        assertThat(data(get(BASE, adminLogin("fin01")))).hasSize(28);
        assertThat(data(get(BASE, adminLogin("admin")))).hasSize(28);
        assertCode(get(BASE, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, userToken("param-user")), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, verifyToken(1, 1, 1)), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void updateRequiresSuperAdminRoleAndPassword() throws Exception {
        String url = BASE + "/verify.cancel_minutes";
        Map<String, Object> ok = Map.of("value", "15", "superPassword", "yqcard123");
        // 角色：运营 / 财务 2002
        assertCode(post(url, ok, adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(post(url, ok, adminLogin("fin01")), ErrorCode.FORBIDDEN);
        // 二次确认：密码错 / 缺失 2002
        String admin = adminLogin("admin");
        assertCode(post(url, Map.of("value", "15", "superPassword", "wrong"), admin), ErrorCode.FORBIDDEN);
        assertCode(post(url, Map.of("value", "15"), admin), ErrorCode.PARAM);
        // 取值：缺失 / 超范围 / 非数字 / 不存在的键 / 非法 JSON → 1001
        assertCode(post(url, Map.of("superPassword", "yqcard123"), admin), ErrorCode.PARAM);
        assertCode(post(url, Map.of("value", "61", "superPassword", "yqcard123"), admin), ErrorCode.PARAM);
        assertCode(post(url, Map.of("value", "0", "superPassword", "yqcard123"), admin), ErrorCode.PARAM);
        assertCode(post(url, Map.of("value", "abc", "superPassword", "yqcard123"), admin), ErrorCode.PARAM);
        assertCode(post(BASE + "/no.such.param", ok, admin), ErrorCode.PARAM);
        assertCode(post(BASE + "/pay.company_account", Map.of("value", "{not json", "superPassword", "yqcard123"), admin),
                ErrorCode.PARAM);
        assertThat(paramService.getInt("verify.cancel_minutes")).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'param_change'", Integer.class))
                .isZero();
    }

    @Test
    void superAdminUpdatesValueWritesAuditAndRecordsEditor() throws Exception {
        String admin = adminLogin("admin");
        long adminId = data(post("/api/v1/admin/auth/login", Map.of("account", "admin", "password", "yqcard123"), null))
                .get("adminId").asLong();

        JsonNode result = data(post(BASE + "/verify.cancel_minutes",
                Map.of("value", "15", "superPassword", "yqcard123"), admin));

        assertThat(result.get("ok").asBoolean()).isTrue();
        assertThat(result.get("paramValue").asText()).isEqualTo("15");
        assertThat(paramService.getInt("verify.cancel_minutes")).isEqualTo(15);

        JsonNode cap = param(data(get(BASE, adminLogin("ops01"))), "verify.cancel_minutes");
        assertThat(cap.get("paramValue").asText()).isEqualTo("15");
        assertThat(cap.get("updateByName").asText()).isEqualTo("超级管理员");
        assertThat(cap.get("updateBy").asLong()).isEqualTo(adminId);
        assertThat(cap.get("updateTime").asText()).isNotBlank();

        List<Map<String, Object>> audits = jdbc.queryForList(
                "SELECT * FROM t_audit_log WHERE action = 'param_change'");
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).get("target_type")).isEqualTo("param");
        assertThat(audits.get(0).get("target_id")).isEqualTo("verify.cancel_minutes");
        assertThat(audits.get(0).get("before_json").toString()).contains("\"10\"");
        assertThat(audits.get(0).get("after_json").toString()).contains("\"15\"");
        assertThat(((Number) audits.get(0).get("operator_type")).intValue()).isEqualTo(1);
        assertThat(((Number) audits.get(0).get("operator_id")).longValue()).isEqualTo(adminId);
    }

    @Test
    void jsonParamAcceptsValidJson() throws Exception {
        JsonNode result = data(post(BASE + "/pay.company_account", Map.of(
                "value", "{\"name\":\"阳泉文旅卡\",\"bank\":\"工行\",\"account\":\"0409 0000\"}",
                "superPassword", "yqcard123"), adminLogin("admin")));
        assertThat(result.get("ok").asBoolean()).isTrue();
        assertThat(paramService.get("pay.company_account")).contains("工行");
    }
}
