package cn.yqcard.trade.product;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 用户端产品接口：#2 列表（字段、排序、soldOut）、#3 详情（正常 + 下架 1001）。公开 GET，无需登录。 */
class ProductUserApiTest extends TradeCardTestBase {
    @Autowired
    ProductAdminService productAdminService;

    private long createProduct(String name, int sort, int status) {
        long id = productAdminService.create(new cn.yqcard.trade.product.dto.ProductDtos.SaveProductReq(
                name, null, null, "权益说明", "使用规则", "退改规则", sort, null)).id();
        jdbc.update("UPDATE t_card_product SET status = ? WHERE id = ?", status, id);
        return id;
    }

    /** 经 HTTP 用超管建规则（学生限量规则需要超管二次确认）。 */
    private void createRule(long productId, int channelType, String price, int minQty, int maxQty, int stockLimit)
            throws Exception {
        data(post("/api/v1/admin/price-rules", Map.of(
                "productId", productId, "channelType", channelType, "price", price,
                "minQty", minQty, "maxQty", maxQty, "stockLimit", stockLimit, "status", 1,
                "superPassword", "yqcard123"), adminLogin("admin")));
    }

    @Test
    void listReturnsOnShelfProductsSortedWithPrices() throws Exception {
        long sortFirst = createProduct("A 排最前", 0, 1);
        long sortLast = createProduct("Z 排最后", 5, 1);
        createProduct("已下架不出现", 1, 0);
        createRule(sortFirst, 1, "90.00", 1, 9999, 0);
        createRule(sortFirst, 1, "80.00", 10000, 0, 0);
        createRule(sortFirst, 2, "95.00", 1, 0, 0);
        createRule(sortFirst, 3, "45.00", 1, 0, 100);

        JsonNode list = data(get("/api/v1/products", null));
        assertThat(list).isNotEmpty();
        // 按 sort、id 升序；下架的不出现
        assertThat(list.findValuesAsText("productName"))
                .containsSubsequence("A 排最前", "阳泉文旅权益年卡 2027", "Z 排最后")
                .doesNotContain("已下架不出现");

        JsonNode first = list.get(0);
        assertThat(first.get("id").asLong()).isEqualTo(sortFirst);
        assertThat(first.get("benefitDesc").asText()).isEqualTo("权益说明");
        assertThat(first.get("validDays").asInt()).isEqualTo(365);
        assertThat(first.get("realnameLimitDays").asInt()).isEqualTo(90);
        assertThat(first.has("usageRules")).isFalse();
        JsonNode prices = first.get("prices");
        assertThat(prices).hasSize(4);
        // prices 按渠道、minQty 排序；金额是字符串；note 规则
        assertThat(prices.get(0).get("channelType").asInt()).isEqualTo(1);
        assertThat(prices.get(0).get("channelName").asText()).isEqualTo("工会");
        assertThat(prices.get(0).get("price").asText()).isEqualTo("90.00");
        assertThat(prices.get(0).get("note").asText()).isEmpty();
        assertThat(prices.get(0).get("soldOut").asBoolean()).isFalse();
        assertThat(prices.get(1).get("note").asText()).isEqualTo("≥10000 张");
        assertThat(prices.get(2).get("channelName").asText()).isEqualTo("市民");
        assertThat(prices.get(2).get("note").asText()).isEmpty();
        assertThat(prices.get(3).get("channelName").asText()).isEqualTo("学生");
        assertThat(prices.get(3).get("note").asText()).isEqualTo("限量 100 张 · 需上传学生证");
        assertThat(prices.get(3).get("soldOut").asBoolean()).isFalse();
    }

    @Test
    void soldOutIsComputedFromStockLimit() throws Exception {
        long productId = createProduct("限量测试", 0, 1);
        createRule(productId, 2, "98.00", 1, 0, 2);
        // 售罄后规则被置 0，列表里的 prices 只取启用规则 → soldOut 无从体现；这里把规则保持启用、只把 sold_count 顶满
        jdbc.update("UPDATE t_price_rule SET sold_count = 2 WHERE product_id = ? AND channel_type = 2", productId);
        jdbc.update("UPDATE t_price_rule SET status = 0 WHERE product_id = ? AND channel_type <> 2", productId);

        JsonNode list = data(get("/api/v1/products", null));
        JsonNode mine = null;
        for (JsonNode p : list) {
            if (p.get("id").asLong() == productId) {
                mine = p;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("prices")).hasSize(1);
        assertThat(mine.get("prices").get(0).get("soldOut").asBoolean()).isTrue();
    }

    @Test
    void detailIncludesMerchantsAndRules() throws Exception {
        JsonNode d = data(get("/api/v1/products/1", null));
        assertThat(d.get("id").asLong()).isEqualTo(1L);
        assertThat(d.get("productName").asText()).isEqualTo("阳泉文旅权益年卡 2027");
        assertThat(d.get("prices")).hasSize(4);
        // 种子产品没有配置规则文案，字段不出现；新建产品带文案时返回
        assertThat(d.hasNonNull("usageRules")).isFalse();
        long id = createProduct("带规则文案", 0, 1);
        JsonNode mine = data(get("/api/v1/products/" + id, null));
        assertThat(mine.get("usageRules").asText()).isEqualTo("使用规则");
        assertThat(mine.get("refundRuleText").asText()).isEqualTo("退改规则");
        assertThat(mine.get("merchants")).isEmpty();
        // 6 家景区 × 产品 1 的权益配置
        JsonNode merchants = d.get("merchants");
        assertThat(merchants).hasSize(6);
        assertThat(merchants.get(0).get("id").asLong()).isEqualTo(1L);
        assertThat(merchants.get(0).get("name").asText()).isEqualTo("娘子关景区");
        assertThat(merchants.get(0).get("tier").asText()).isEqualTo("A");
        assertThat(merchants.get(0).get("regionName").asText()).isEqualTo("平定县");
        // 停用的权益不再展示
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 6");
        assertThat(data(get("/api/v1/products/1", null)).get("merchants")).hasSize(5);
    }

    @Test
    void detailOfMissingOrOffShelfProductIsParamError() throws Exception {
        assertCode(get("/api/v1/products/999999", null), ErrorCode.PARAM);
        assertThat(msg(get("/api/v1/products/999999", null))).isEqualTo("该产品已下架");

        jdbc.update("UPDATE t_card_product SET status = 0 WHERE id = 1");
        assertCode(get("/api/v1/products/1", null), ErrorCode.PARAM);
        assertThat(msg(get("/api/v1/products/1", null))).isEqualTo("该产品已下架");
    }
}
