package cn.yqcard.trade.product;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import cn.yqcard.trade.product.dto.ProductDtos.SaveProductReq;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台产品接口：#51 列表、#52 新增（t_goods 多一行且 goodsId 回填）、#53 编辑（含上下架 + 审计）、无 token 2001。 */
class AdminProductApiTest extends TradeCardTestBase {

    @Test
    void createProductInsertsGoodsRowAndReturnsGoodsId() throws Exception {
        String admin = adminLogin("ops01");
        int goodsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM t_goods", Integer.class);

        JsonNode data = data(post("/api/v1/admin/products", Map.of(
                "productName", "测试年卡 2028",
                "benefitDesc", "权益说明",
                "usageRules", "使用规则",
                "refundRuleText", "退改规则",
                "sort", 2), admin));
        long id = data.get("id").asLong();
        long goodsId = data.get("goodsId").asLong();

        assertThat(goodsId).isPositive();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_goods", Integer.class)).isEqualTo(goodsBefore + 1);
        Map<String, Object> goods = jdbc.queryForMap("SELECT * FROM t_goods WHERE id = ?", goodsId);
        assertThat(goods.get("product_type")).isEqualTo(2);
        assertThat(goods.get("name")).isEqualTo("测试年卡 2028");
        assertThat(((Number) goods.get("price")).doubleValue()).isZero();
        assertThat(goods.get("status")).isEqualTo(1);
        Map<String, Object> product = jdbc.queryForMap("SELECT * FROM t_card_product WHERE id = ?", id);
        assertThat(((Number) product.get("goods_id")).longValue()).isEqualTo(goodsId);
        assertThat(product.get("valid_days")).isEqualTo(365);
        assertThat(product.get("realname_limit_days")).isEqualTo(90);
        assertThat(product.get("status")).isEqualTo(1);
        assertThat(product.get("sort")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_audit_log WHERE action = 'product_create' AND target_type = 'product' AND target_id = ?",
                Integer.class, String.valueOf(id))).isEqualTo(1);
        // 审计记录了运营账号
        assertThat(jdbc.queryForObject(
                "SELECT operator_name FROM t_audit_log WHERE action = 'product_create' AND target_id = ?",
                String.class, String.valueOf(id))).isEqualTo("运营专员");
    }

    @Test
    void createProductValidatesName() throws Exception {
        String admin = adminLogin("ops01");
        assertCode(post("/api/v1/admin/products", Map.of("sort", 1), admin), ErrorCode.PARAM);
        assertThat(msg(post("/api/v1/admin/products", Map.of("productName", "  "), admin))).contains("productName");
        assertThat(msg(post("/api/v1/admin/products", Map.of("productName", "x".repeat(65)), admin)))
                .contains("64");
        assertThat(msg(post("/api/v1/admin/products", Map.of("productName", "ok", "validDays", 0), admin)))
                .contains("有效期天数");
    }

    @Test
    void updateProductChangesFieldsAndShelfStateAndWritesAudit() throws Exception {
        String admin = adminLogin("ops01");
        long id = data(post("/api/v1/admin/products", Map.of("productName", "改名前"), admin)).get("id").asLong();

        JsonNode ok = data(put("/api/v1/admin/products/" + id, Map.of(
                "productName", "改名后",
                "validDays", 400,
                "realnameLimitDays", 60,
                "benefitDesc", "新权益说明",
                "sort", 9,
                "status", 0), admin));
        assertThat(ok.get("ok").asBoolean()).isTrue();

        Map<String, Object> product = jdbc.queryForMap("SELECT * FROM t_card_product WHERE id = ?", id);
        assertThat(product.get("product_name")).isEqualTo("改名后");
        assertThat(product.get("valid_days")).isEqualTo(400);
        assertThat(product.get("realname_limit_days")).isEqualTo(60);
        assertThat(product.get("benefit_desc")).isEqualTo("新权益说明");
        assertThat(product.get("sort")).isEqualTo(9);
        assertThat(product.get("status")).isEqualTo(0);
        // 替身商品行同步名称与状态
        Map<String, Object> goods = jdbc.queryForMap(
                "SELECT * FROM t_goods WHERE id = (SELECT goods_id FROM t_card_product WHERE id = ?)", id);
        assertThat(goods.get("name")).isEqualTo("改名后");
        assertThat(goods.get("status")).isEqualTo(0);

        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT * FROM t_audit_log WHERE action = 'product_update' AND target_type = 'product' AND target_id = ?",
                String.valueOf(id));
        assertThat(json(audit.get("before_json"))).contains("改名前").contains("\"status\": 1");
        assertThat(json(audit.get("after_json"))).contains("改名后").contains("\"status\": 0");

        // 只改 status（其它字段为 null 时保持不变）
        data(put("/api/v1/admin/products/" + id, Map.of("status", 1), admin));
        product = jdbc.queryForMap("SELECT * FROM t_card_product WHERE id = ?", id);
        assertThat(product.get("status")).isEqualTo(1);
        assertThat(product.get("product_name")).isEqualTo("改名后");

        // 列表按 status 过滤
        JsonNode offShelf = data(get("/api/v1/admin/products?status=0&pageSize=100", admin));
        assertThat(offShelf.get("list").findValuesAsText("id")).doesNotContain(String.valueOf(id));
        assertThat(data(get("/api/v1/admin/products?status=1&pageSize=100", admin)).get("list")
                .findValuesAsText("id")).contains(String.valueOf(id));
    }

    @Test
    void updateMissingProductIsParamError() throws Exception {
        assertCode(put("/api/v1/admin/products/999999", Map.of("productName", "x"), adminLogin("ops01")),
                ErrorCode.PARAM);
    }

    @Test
    void productListIncludesAllPriceRulesWithSoldCount() throws Exception {
        data(post("/api/v1/admin/products", Map.of("productName", "带规则的产品"), adminLogin("ops01")));
        long id = jdbc.queryForObject("SELECT id FROM t_card_product WHERE product_name = '带规则的产品'",
                Long.class);
        data(post("/api/v1/admin/price-rules", Map.of(
                "productId", id, "channelType", 2, "price", "98.00", "minQty", 1, "maxQty", 0,
                "stockLimit", 0, "status", 1), adminLogin("ops01")));
        data(post("/api/v1/admin/price-rules", Map.of(
                "productId", id, "channelType", 3, "price", "49.00", "minQty", 1, "maxQty", 0,
                "stockLimit", 100, "status", 0, "superPassword", "yqcard123"), adminLogin("admin")));
        jdbc.update("UPDATE t_price_rule SET sold_count = 7 WHERE product_id = ? AND channel_type = 2", id);

        JsonNode page = data(get("/api/v1/admin/products?pageSize=100", adminLogin("ops01")));
        JsonNode mine = null;
        for (JsonNode p : page.get("list")) {
            if (p.get("id").asLong() == id) {
                mine = p;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("goodsId").asLong()).isPositive();
        assertThat(mine.get("prices")).hasSize(2);
        assertThat(mine.get("prices").get(0).get("soldCount").asInt()).isEqualTo(7);
        assertThat(mine.get("prices").get(0).get("channelName").asText()).isEqualTo("市民");
        assertThat(mine.get("prices").get(1).get("status").asInt()).isZero();
        assertThat(page.get("total").asLong()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void adminProductApisRequireAdminToken() throws Exception {
        assertCode(post("/api/v1/admin/products", Map.of("productName", "x"), null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/products", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/products", userToken("prod-user-" + tag())), ErrorCode.UNAUTHORIZED);
        // 财务不能维护产品（2002）
        assertCode(post("/api/v1/admin/products", Map.of("productName", "x"), adminLogin("fin01")),
                ErrorCode.FORBIDDEN);
    }
}
