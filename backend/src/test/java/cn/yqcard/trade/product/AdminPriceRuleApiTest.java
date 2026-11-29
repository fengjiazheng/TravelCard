package cn.yqcard.trade.product;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 后台价格规则：#54 列表；#55 新增 / 编辑；阶梯重叠 1001；学生限量修改须超管二次确认（ops01 → 2002、
 * admin 不带 superPassword → 2002、admin 带密码 → 成功且写 price_rule_stock_change 审计）；编辑不重置 soldCount。
 */
class AdminPriceRuleApiTest extends TradeCardTestBase {
    @Autowired
    ProductAdminService productAdminService;

    private long newProduct() {
        return productAdminService.create(new cn.yqcard.trade.product.dto.ProductDtos.SaveProductReq(
                "价格规则测试产品", null, null, null, null, null, 0, null)).id();
    }

    private Map<String, Object> rule(long productId, int channelType, String price, int minQty, int maxQty,
                                     int stockLimit) {
        return new java.util.HashMap<>(Map.of(
                "productId", productId, "channelType", channelType, "price", price,
                "minQty", minQty, "maxQty", maxQty, "stockLimit", stockLimit, "status", 1));
    }

    private Map<String, Object> stored(long ruleId) {
        return jdbc.queryForMap("SELECT * FROM t_price_rule WHERE id = ?", ruleId);
    }

    @Test
    void listReturnsAllStatesOptionallyFilteredByProduct() throws Exception {
        String admin = adminLogin("ops01");
        JsonNode all = data(get("/api/v1/admin/price-rules", admin));
        assertThat(all).hasSize(4);
        JsonNode first = null;
        for (JsonNode r : all) {
            if (r.get("id").asLong() == 1L) {
                first = r;
            }
        }
        assertThat(first).isNotNull();
        assertThat(first.get("channelName").asText()).isEqualTo("市民");
        assertThat(first.get("price").asText()).isEqualTo("98.00");
        assertThat(first.get("soldCount").asInt()).isEqualTo(
                jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class));
        assertThat(first.get("status").asInt()).isEqualTo(1);

        long id = newProduct();
        data(post("/api/v1/admin/price-rules", rule(id, 2, "88.00", 1, 0, 0), admin));
        data(post("/api/v1/admin/price-rules", rule(id, 1, "80.00", 1, 0, 0), admin));
        jdbc.update("UPDATE t_price_rule SET status = 0 WHERE product_id = ? AND channel_type = 1", id);
        JsonNode mine = data(get("/api/v1/admin/price-rules?productId=" + id, admin));
        assertThat(mine).hasSize(2);
        assertThat(mine.get(0).get("channelType").asInt()).isEqualTo(1);
        assertThat(mine.get(0).get("status").asInt()).isZero();
        assertThat(mine.get(1).get("channelType").asInt()).isEqualTo(2);
    }

    @Test
    void createAndEditRule() throws Exception {
        String admin = adminLogin("ops01");
        long id = newProduct();
        data(post("/api/v1/admin/price-rules", rule(id, 1, "93.00", 1, 99999, 0), admin));
        data(post("/api/v1/admin/price-rules", rule(id, 1, "88.00", 99999, 0, 0), admin));
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM t_price_rule WHERE product_id = ?", Integer.class, id);
        assertThat(count).isEqualTo(2);
        Long ruleId = jdbc.queryForObject(
                "SELECT id FROM t_price_rule WHERE product_id = ? AND min_qty = 99999", Long.class, id);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'price_rule_create' AND target_type = 'price_rule' AND target_id = ?",
                Integer.class, String.valueOf(ruleId))).isEqualTo(1);

        // 编辑：改价格与生效区间
        Map<String, Object> edit = rule(id, 1, "86.00", 99999, 0, 0);
        edit.put("id", ruleId);
        edit.put("startTime", "2026-12-01 00:00:00");
        edit.put("endTime", "2026-12-31 23:59:59");
        assertThat(data(post("/api/v1/admin/price-rules", edit, admin)).get("ok").asBoolean()).isTrue();
        Map<String, Object> stored = stored(ruleId);
        assertThat(((Number) stored.get("price")).doubleValue()).isEqualTo(86.00);
        assertThat(stored.get("start_time")).isNotNull();
        assertThat(stored.get("end_time")).isNotNull();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'price_rule_update' AND target_type = 'price_rule' AND target_id = ?",
                Integer.class, String.valueOf(ruleId))).isEqualTo(1);
    }

    @Test
    void validationErrorsAreParamErrors() throws Exception {
        String admin = adminLogin("ops01");
        long id = newProduct();
        assertCode(post("/api/v1/admin/price-rules", rule(999999, 2, "98.00", 1, 0, 0), admin), ErrorCode.PARAM);
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "0.00", 1, 0, 0), admin))).contains("price");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "10000.00", 1, 0, 0), admin))).contains("price");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "98.00", 0, 0, 0), admin))).contains("minQty");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "98.00", 10, 10, 0), admin))).contains("maxQty");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "98.00", 1, 0, -1), admin))).contains("stockLimit");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 9, "98.00", 1, 0, 0), admin))).contains("channelType");
    }

    @Test
    void overlappingLadderIsRejected() throws Exception {
        String admin = adminLogin("ops01");
        long id = newProduct();
        // 工会阶梯：[1, 99999) 与 [10000, ∞) 重叠（种子数据里工会规则本身就是这种写法，新增时会拦）
        data(post("/api/v1/admin/price-rules", rule(id, 1, "93.00", 1, 99999, 0), admin));
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 1, "88.00", 10000, 0, 0), admin)))
                .isEqualTo("阶梯区间重叠");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 1, "88.00", 50, 100, 0), admin)))
                .isEqualTo("阶梯区间重叠");
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 1, "88.00", 99998, 0, 0), admin)))
                .isEqualTo("阶梯区间重叠");
        // 不重叠：[99999, ∞) 紧接在 [1, 99999) 之后；别的渠道互不影响
        data(post("/api/v1/admin/price-rules", rule(id, 1, "85.00", 99999, 0, 0), admin));
        Long upperRule = jdbc.queryForObject(
                "SELECT id FROM t_price_rule WHERE product_id = ? AND channel_type = 1 AND min_qty = 99999",
                Long.class, id);
        data(post("/api/v1/admin/price-rules", rule(id, 2, "98.00", 1, 0, 0), admin));
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 2, "90.00", 5, 10, 0), admin)))
                .isEqualTo("阶梯区间重叠");

        // 编辑成与自己原来的区间不冲突（排除自身），改成带上限也行
        Map<String, Object> edit = rule(id, 1, "84.00", 99999, 100000, 0);
        edit.put("id", upperRule);
        data(post("/api/v1/admin/price-rules", edit, admin));
        assertThat(stored(upperRule).get("price").toString()).isEqualTo("84.00");
        // 编辑成与兄弟规则冲突的区间 → 1001
        Map<String, Object> conflict = rule(id, 1, "84.00", 50000, 60000, 0);
        conflict.put("id", upperRule);
        assertCode(post("/api/v1/admin/price-rules", conflict, admin), ErrorCode.PARAM);
        assertThat(stored(upperRule).get("max_qty")).isEqualTo(100000);
    }

    @Test
    void onlyOneStudentRulePerProduct() throws Exception {
        String admin = adminLogin("admin");
        long id = newProduct();
        data(post("/api/v1/admin/price-rules", rule(id, 3, "49.00", 1, 0, 0), admin));
        assertThat(msg(post("/api/v1/admin/price-rules", rule(id, 3, "48.00", 1, 0, 0), admin)))
                .isEqualTo("每个产品只能有一条学生价格规则");
    }

    @Test
    void changingStudentStockLimitRequiresSuperAdminAndPassword() throws Exception {
        long id = newProduct();
        Map<String, Object> student = rule(id, 3, "49.00", 1, 0, 3000);

        // 运营不是超管 → 2002
        assertCode(post("/api/v1/admin/price-rules", student, adminLogin("ops01")), ErrorCode.FORBIDDEN);
        // 财务 → 2002（角色拦截）
        assertCode(post("/api/v1/admin/price-rules", student, adminLogin("fin01")), ErrorCode.FORBIDDEN);
        // 超管但不带 superPassword → 2002
        assertCode(post("/api/v1/admin/price-rules", student, adminLogin("admin")), ErrorCode.FORBIDDEN);
        // 超管但密码错 → 2002
        student.put("superPassword", "wrong-password");
        assertCode(post("/api/v1/admin/price-rules", student, adminLogin("admin")), ErrorCode.FORBIDDEN);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_price_rule WHERE product_id = ?", Integer.class, id))
                .isZero();

        // 超管 + 正确密码 → 成功，并写 price_rule_stock_change 审计
        student.put("superPassword", "yqcard123");
        assertThat(data(post("/api/v1/admin/price-rules", student, adminLogin("admin"))).get("ok").asBoolean()).isTrue();
        Long ruleId = jdbc.queryForObject("SELECT id FROM t_price_rule WHERE product_id = ?", Long.class, id);
        assertThat(stored(ruleId).get("stock_limit")).isEqualTo(3000);
        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT * FROM t_audit_log WHERE action = 'price_rule_stock_change' AND target_type = 'price_rule' AND target_id = ?",
                String.valueOf(ruleId));
        assertThat(json(audit.get("after_json"))).contains("3000");
        assertThat(audit.get("before_json")).isNull();

        // 编辑：限量 3000 → 5000 需要二次确认
        Map<String, Object> change = rule(id, 3, "49.00", 1, 0, 5000);
        change.put("id", ruleId);
        assertCode(post("/api/v1/admin/price-rules", change, adminLogin("admin")), ErrorCode.FORBIDDEN);
        change.put("superPassword", "yqcard123");
        data(post("/api/v1/admin/price-rules", change, adminLogin("admin")));
        assertThat(stored(ruleId).get("stock_limit")).isEqualTo(5000);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'price_rule_stock_change' AND target_id = ?",
                Integer.class, String.valueOf(ruleId))).isEqualTo(2);
    }

    @Test
    void editingOtherFieldsOfStudentRuleNeedsNoPasswordAndKeepsSoldCount() throws Exception {
        String ops = adminLogin("ops01");
        // 种子学生规则 id=4：限量 3000
        jdbc.update("UPDATE t_price_rule SET sold_count = 5 WHERE id = 4");
        Map<String, Object> edit = rule(1, 3, "48.00", 1, 0, 3000);
        edit.put("id", 4L);
        assertThat(data(post("/api/v1/admin/price-rules", edit, ops)).get("ok").asBoolean()).isTrue();
        Map<String, Object> stored = stored(4);
        assertThat(stored.get("price").toString()).isEqualTo("48.00");
        assertThat(stored.get("sold_count")).isEqualTo(5);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'price_rule_stock_change' AND target_id = '4'",
                Integer.class)).isZero();

        // 新增学生规则不限量（stockLimit=0）不需要二次确认
        long id = newProduct();
        assertThat(data(post("/api/v1/admin/price-rules", rule(id, 3, "49.00", 1, 0, 0), ops)).get("ok").asBoolean())
                .isTrue();
    }

    @Test
    void priceRuleApisRequireAdminToken() throws Exception {
        assertCode(get("/api/v1/admin/price-rules", null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/admin/price-rules", rule(newProduct(), 2, "98.00", 1, 0, 0), null),
                ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/price-rules", adminLogin("fin01")), ErrorCode.FORBIDDEN);
    }
}
