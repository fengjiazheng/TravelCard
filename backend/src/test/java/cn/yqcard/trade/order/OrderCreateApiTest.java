package cn.yqcard.trade.order;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.trade.TradeCardTestBase;
import cn.yqcard.trade.product.ProductAdminService;
import cn.yqcard.trade.product.dto.ProductDtos;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * #4 下单（文档 9.3 用例 2、7）：勾选校验、工会规则、正常下单 + 库存扣减、requestId 幂等、一证 N 张预检、学生卡限购、登录态。
 */
class OrderCreateApiTest extends TradeCardTestBase {
    @Autowired
    TradeStockService stockService;
    @Autowired
    TradeSpi tradeSpi;
    @Autowired
    ProductAdminService productAdminService;

    private static Map<String, Object> order(long productId, long ruleId, int qty, boolean confirmed, String requestId) {
        Map<String, Object> m = new HashMap<>();
        m.put("productId", productId);
        m.put("priceRuleId", ruleId);
        m.put("qty", qty);
        m.put("invoiceType", 1);
        m.put("noRefundConfirmed", confirmed);
        m.put("requestId", requestId);
        return m;
    }

    private int soldCount(long ruleId) {
        return jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = ?", Integer.class, ruleId);
    }

    private int ruleStatus(long ruleId) {
        return jdbc.queryForObject("SELECT status FROM t_price_rule WHERE id = ?", Integer.class, ruleId);
    }

    @Test
    void checkboxesAndParamsAreValidated() throws Exception {
        String token = userToken("oc-param-" + tag());
        JsonNode noConfirm = post("/api/v1/orders", order(1, 1, 1, false, "r1-" + tag()), token);
        assertCode(noConfirm, ErrorCode.PARAM);
        assertThat(msg(noConfirm)).isEqualTo("请先阅读并知悉：卡开出后不支持退款");
        assertThat(msg(post("/api/v1/orders", order(1, 1, 3, true, "r2-" + tag()), token))).contains("1~2");
        assertThat(msg(post("/api/v1/orders", order(1, 1, 0, true, "r3-" + tag()), token))).contains("1~2");
        assertThat(msg(post("/api/v1/orders", order(1, 1, 1, true, " "), token))).contains("requestId");
        Map<String, Object> company = order(1, 1, 1, true, "r4-" + tag());
        company.put("invoiceType", 2);
        assertThat(msg(post("/api/v1/orders", company, token))).contains("单位发票");
    }

    @Test
    void productAndRuleValidation() throws Exception {
        String token = userToken("oc-rule-" + tag());
        long other = productAdminService.create(new ProductDtos.SaveProductReq("别的产品", null, null, null, null, null, 0, null)).id();
        assertThat(msg(post("/api/v1/orders", order(999999, 1, 1, true, "p1-" + tag()), token))).isEqualTo("该产品已下架");
        assertThat(msg(post("/api/v1/orders", order(1, 999999, 1, true, "p2-" + tag()), token))).isEqualTo("价格规则不存在");
        assertThat(msg(post("/api/v1/orders", order(1, 2, 1, true, "p3-" + tag()), token))).isEqualTo("工会渠道请通过工会团购下单");
        // 规则不属于该产品
        assertThat(msg(post("/api/v1/orders", order(other, 1, 1, true, "p4-" + tag()), token))).isEqualTo("价格规则不存在");
        // 停用规则 → 5002
        jdbc.update("UPDATE t_price_rule SET status = 0 WHERE id = 1");
        assertCode(post("/api/v1/orders", order(1, 1, 1, true, "p5-" + tag()), token), ErrorCode.STOCK_OUT);
        jdbc.update("UPDATE t_price_rule SET status = 1 WHERE id = 1");
        // 不在生效期 → 1001
        jdbc.update("UPDATE t_price_rule SET start_time = ? WHERE id = 1", cn.yqcard.common.Yq.now().plusDays(1));
        assertThat(msg(post("/api/v1/orders", order(1, 1, 1, true, "p6-" + tag()), token))).isEqualTo("该价格未在生效期内");
        jdbc.update("UPDATE t_price_rule SET start_time = NULL, end_time = ? WHERE id = 1", cn.yqcard.common.Yq.now().minusDays(1));
        assertThat(msg(post("/api/v1/orders", order(1, 1, 1, true, "p7-" + tag()), token))).isEqualTo("该价格未在生效期内");
        jdbc.update("UPDATE t_price_rule SET end_time = NULL WHERE id = 1");
        // 下架产品
        jdbc.update("UPDATE t_card_product SET status = 0 WHERE id = 1");
        assertThat(msg(post("/api/v1/orders", order(1, 1, 1, true, "p8-" + tag()), token))).isEqualTo("该产品已下架");
    }

    @Test
    void createOrderDeductsStockAndIsIdempotentByRequestId() throws Exception {
        String me = "oc-ok-" + tag();
        String token = userToken(me);
        long userId = userId(me);
        int before = soldCount(1);
        String requestId = "req-" + tag();

        JsonNode d = data(post("/api/v1/orders", order(1, 1, 2, true, requestId), token));
        String orderNo = d.get("orderNo").asText();
        assertThat(orderNo).startsWith("DD").hasSize(15);
        assertThat(d.get("payAmount").asText()).isEqualTo("196.00");
        assertThat(d.has("previewExpireDate")).isFalse();
        assertThat(soldCount(1)).isEqualTo(before + 2);
        Map<String, Object> ext = jdbc.queryForMap("SELECT * FROM t_order_ext WHERE order_no = ?", orderNo);
        OrderEntity order = orderService.requireByNo(orderNo);
        assertThat(((Number) ext.get("order_id")).longValue()).isEqualTo(order.getId());
        assertThat(ext.get("biz_type")).isEqualTo(1);
        assertThat(((Number) ext.get("product_id")).longValue()).isEqualTo(1L);
        assertThat(((Number) ext.get("price_rule_id")).longValue()).isEqualTo(1L);
        assertThat(ext.get("channel_type")).isEqualTo(2);
        assertThat(ext.get("channel_id")).isNull();
        assertThat(ext.get("card_qty")).isEqualTo(2);
        assertThat(ext.get("no_refund_confirmed")).isEqualTo(1);
        assertThat(ext.get("invoice_type")).isEqualTo(1);
        assertThat(ext.get("refund_type")).isEqualTo(0);
        assertThat(ext.get("refund_status")).isEqualTo(0);
        assertThat(order.getStatus()).isEqualTo(OrderService.STATUS_UNPAID);
        assertThat(order.getUserId()).isEqualTo(userId);
        assertThat(order.getBizType()).isEqualTo(1);
        assertThat(order.getTotalAmount().compareTo(bd("196.00"))).isZero();

        // 同 requestId 重复提交 → 同一订单号，库存不再扣
        assertThat(data(post("/api/v1/orders", order(1, 1, 2, true, requestId), token)).get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(soldCount(1)).isEqualTo(before + 2);
        // 新 requestId → 新订单
        assertThat(data(post("/api/v1/orders", order(1, 1, 1, true, "req2-" + tag()), token)).get("orderNo").asText())
                .isNotEqualTo(orderNo);
        assertThat(soldCount(1)).isEqualTo(before + 3);
    }

    @Test
    void quotaPrecheckAndStudentLimit() throws Exception {
        String user = "oc-quota-" + tag();
        String token = userToken(user);
        long userId = userId(user);
        String id = newIdCard();
        long first = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "张三", id, "13906000001");
        newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "张三", id, "13906000002");
        // 已有 2 张占名额 → 再买 1 张 → 4001
        assertCode(post("/api/v1/orders", order(1, 1, 1, true, "q1-" + tag()), token), ErrorCode.REALNAME_LIMIT);
        // 已有 1 张占名额 → 买 2 张 → 4001；买 1 张可以
        jdbc.update("UPDATE t_card SET status = 4 WHERE id = ?", first);
        assertCode(post("/api/v1/orders", order(1, 1, 2, true, "q2-" + tag()), token), ErrorCode.REALNAME_LIMIT);
        assertThat(data(post("/api/v1/orders", order(1, 1, 1, true, "q3-" + tag()), token)).get("payAmount").asText())
                .isEqualTo("98.00");

        // 学生卡：同一证件限 1 张（已实名审核中的学生卡占名额）
        String stu = "oc-stu-" + tag();
        String stuToken = userToken(stu);
        long stuId = userId(stu);
        long pending = newPendingCard(stuId, CardStatus.CHANNEL_STUDENT);
        holderService.realname(pending, stuId,
                jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, stuId),
                new cn.yqcard.card.service.HolderService.RealnameCmd("学生", newIdCard(), "13906000003"));
        JsonNode second = post("/api/v1/orders", order(1, 4, 1, true, "q4-" + tag()), stuToken);
        assertCode(second, ErrorCode.PARAM);
        assertThat(msg(second)).isEqualTo("同一证件限 1 张学生卡");
        // 市民卡不受影响
        assertThat(data(post("/api/v1/orders", order(1, 1, 1, true, "q5-" + tag()), stuToken)).get("orderNo").asText())
                .startsWith("DD");
    }

    @Test
    void stockIsAtomicAndSoldOutRuleIsDisabled() {
        // 学生规则限 3000：已售 2999 时买 2 张 → 5002 且 sold_count 不变；买 1 张 → 成功且规则自动下架；再买 → 5002
        jdbc.update("UPDATE t_price_rule SET sold_count = 2999, status = 1 WHERE id = 4");
        assertThatThrownBy(() -> stockService.deduct(4, 2)).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.STOCK_OUT.code()));
        assertThat(soldCount(4)).isEqualTo(2999);
        assertThat(ruleStatus(4)).isEqualTo(1);
        stockService.deduct(4, 1);
        assertThat(soldCount(4)).isEqualTo(3000);
        assertThat(ruleStatus(4)).isZero();
        assertThatThrownBy(() -> stockService.deduct(4, 1)).isInstanceOf(BizException.class);
        assertThat(soldCount(4)).isEqualTo(3000);
        // 回补不会减成负数
        tradeSpi.releaseStock(4, 5000);
        assertThat(soldCount(4)).isZero();
    }

    @Test
    void createRequiresUserToken() throws Exception {
        assertCode(post("/api/v1/orders", order(1, 1, 1, true, "t1-" + tag()), null), ErrorCode.UNAUTHORIZED);
        assertCode(post("/api/v1/orders", order(1, 1, 1, true, "t2-" + tag()), adminLogin("ops01")), ErrorCode.UNAUTHORIZED);
    }
}
