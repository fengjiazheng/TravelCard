package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台商户配置 #68 列表、#69 新增、#70 编辑（运营 / 超管；写审计）。 */
class AdminMerchantApiTest extends VerifyTestBase {

    private static List<Long> ids(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.get("id").asLong()));
        return ids;
    }

    private static Map<String, Object> newMerchant(String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("merchantName", name);
        return body;
    }

    @Test
    void financeAndAnonymousAreRejected() throws Exception {
        String fin = financeToken();
        assertCode(get("/api/v1/admin/merchants", fin), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/merchants", newMerchant("x"), fin), ErrorCode.FORBIDDEN);
        assertCode(put("/api/v1/admin/merchants/1", newMerchant("x"), fin), ErrorCode.FORBIDDEN);

        assertCode(get("/api/v1/admin/merchants", null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/admin/merchants", newMerchant("x"), null), ErrorCode.UNAUTHORIZED);
        // 持卡人 token 不是后台登录态
        assertCode(get("/api/v1/admin/merchants", userToken("not-admin")), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void operatorAndSuperAdminCanList() throws Exception {
        assertThat(code(get("/api/v1/admin/merchants", operatorToken()))).isZero();
        assertThat(code(get("/api/v1/admin/merchants", superAdminToken()))).isZero();
    }

    @Test
    void pageListsMerchantsSortedWithStatusFilterAndPaging() throws Exception {
        String token = operatorToken();
        JsonNode data = data(get("/api/v1/admin/merchants", token));
        assertThat(data.get("total").asLong()).isEqualTo(6L);
        assertThat(data.get("pageNo").asLong()).isEqualTo(1L);
        assertThat(data.get("pageSize").asLong()).isEqualTo(20L);
        assertThat(ids(data.get("list"))).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);

        JsonNode first = data.get("list").get(0);
        assertThat(first.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(first.get("merchantType").asInt()).isEqualTo(1);
        assertThat(first.get("merchantTypeName").asText()).isEqualTo("景区");
        assertThat(first.get("tier").asText()).isEqualTo("A");
        assertThat(first.get("regionName").asText()).isEqualTo("平定县");
        assertThat(first.get("sort").asInt()).isEqualTo(1);
        assertThat(first.get("status").asInt()).isEqualTo(1);
        assertThat(first.get("createTime").asText()).isNotBlank();
        assertThat(first.get("updateTime").asText()).isNotBlank();

        // 分页
        data = data(get("/api/v1/admin/merchants?pageSize=2&pageNo=2", token));
        assertThat(ids(data.get("list"))).containsExactly(3L, 4L);
        assertThat(data.get("total").asLong()).isEqualTo(6L);
        assertThat(data.get("pageNo").asLong()).isEqualTo(2L);

        // 状态筛选
        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 2");
        data = data(get("/api/v1/admin/merchants?status=0", token));
        assertThat(ids(data.get("list"))).containsExactly(2L);
        assertThat(data.get("list").get(0).get("status").asInt()).isZero();
        assertThat(data(get("/api/v1/admin/merchants?status=1", token)).get("total").asLong()).isEqualTo(5L);
        assertThat(data(get("/api/v1/admin/merchants?status=0", token)).get("total").asLong()).isEqualTo(1L);
    }

    @Test
    void createMerchantAppliesDefaultsAndWritesAudit() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = newMerchant("测试景区甲");
        body.put("tier", "c");
        body.put("regionName", "郊区");
        body.put("lng", "113.5");
        body.put("lat", 37.5);
        body.put("intro", "测试简介");

        JsonNode data = data(post("/api/v1/admin/merchants", body, token));
        long id = data.get("id").asLong();
        assertThat(id).isGreaterThan(6L);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_merchant WHERE id = ?", id);
        assertThat(row.get("merchant_name")).isEqualTo("测试景区甲");
        assertThat(((Number) row.get("merchant_type")).intValue()).isEqualTo(1);
        assertThat(row.get("tier")).isEqualTo("C");
        assertThat(row.get("region_name")).isEqualTo("郊区");
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("sort")).intValue()).isZero();
        assertThat(((java.math.BigDecimal) row.get("lng")).compareTo(new java.math.BigDecimal("113.5"))).isZero();
        assertThat(row.get("intro")).isEqualTo("测试简介");

        assertThat(VerifyFixtures.auditCount(jdbc, "merchant_create", id)).isEqualTo(1);
        // 默认值都不传也行
        long bare = data(post("/api/v1/admin/merchants", newMerchant("测试景区乙"), token)).get("id").asLong();
        row = jdbc.queryForMap("SELECT * FROM t_merchant WHERE id = ?", bare);
        assertThat(row.get("tier")).isEqualTo("B");
        assertThat(VerifyFixtures.auditCount(jdbc, "merchant_create", bare)).isEqualTo(1);
    }

    @Test
    void createRejectsDuplicateNameAndBadTier() throws Exception {
        String token = operatorToken();
        JsonNode dup = post("/api/v1/admin/merchants", newMerchant("娘子关景区"), token);
        assertCode(dup, ErrorCode.PARAM);
        assertThat(msg(dup)).isEqualTo("商户名称已存在");

        // 停用的商户也算重名
        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 5");
        assertCode(post("/api/v1/admin/merchants", newMerchant("翠枫山"), token), ErrorCode.PARAM);

        Map<String, Object> badTier = newMerchant("测试景区丙");
        badTier.put("tier", "E");
        JsonNode tier = post("/api/v1/admin/merchants", badTier, token);
        assertCode(tier, ErrorCode.PARAM);
        assertThat(msg(tier)).contains("档位");

        JsonNode noName = post("/api/v1/admin/merchants", Map.of("tier", "A"), token);
        assertCode(noName, ErrorCode.PARAM);
        assertThat(msg(noName)).isEqualTo("商户名称不能为空");
        assertThat(merchantMapper.selectCount(null)).isEqualTo(6);
    }

    @Test
    void updateChangesGivenFieldsOnlyAndWritesAudit() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = newMerchant("冠山景区（新）");
        body.put("phone", "0353-7654321");
        body.put("status", 0);
        body.put("address", "平定县冠山镇");

        JsonNode data = data(put("/api/v1/admin/merchants/3", body, token));
        assertThat(data.get("ok").asBoolean()).isTrue();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_merchant WHERE id = 3");
        assertThat(row.get("merchant_name")).isEqualTo("冠山景区（新）");
        assertThat(row.get("phone")).isEqualTo("0353-7654321");
        assertThat(row.get("address")).isEqualTo("平定县冠山镇");
        assertThat(((Number) row.get("status")).intValue()).isZero();
        // 未传的字段保持不变
        assertThat(row.get("tier")).isEqualTo("B");
        assertThat(((Number) row.get("sort")).intValue()).isEqualTo(3);
        assertThat(VerifyFixtures.auditCount(jdbc, "merchant_update", 3)).isEqualTo(1);

        // 公开端立刻看不到停用的景区
        assertCode(get("/api/v1/merchants/3", null), ErrorCode.PARAM);
    }

    @Test
    void updateRejectsDuplicateNameAndMissingMerchant() throws Exception {
        String token = operatorToken();
        JsonNode dup = put("/api/v1/admin/merchants/3", newMerchant("藏山景区"), token);
        assertCode(dup, ErrorCode.PARAM);
        assertThat(msg(dup)).isEqualTo("商户名称已存在");

        // 改回自己的名字不算重名
        assertThat(code(put("/api/v1/admin/merchants/3", newMerchant("冠山景区"), token))).isZero();

        JsonNode missing = put("/api/v1/admin/merchants/999", newMerchant("不存在"), token);
        assertCode(missing, ErrorCode.PARAM);
        assertThat(msg(missing)).isEqualTo("商户不存在");

        Map<String, Object> badTier = newMerchant("冠山景区");
        badTier.put("tier", "Z");
        assertCode(put("/api/v1/admin/merchants/3", badTier, token), ErrorCode.PARAM);
    }

    @Test
    void tooLongFieldsAreRejected() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = newMerchant("x".repeat(65));
        JsonNode res = post("/api/v1/admin/merchants", body, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("merchantName");
    }
}
