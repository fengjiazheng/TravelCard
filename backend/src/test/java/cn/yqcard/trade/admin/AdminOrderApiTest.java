package cn.yqcard.trade.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #56 订单列表 / #57 订单详情（文档 B3）：筛选、卡号掩码、操作日志、角色。 */
class AdminOrderApiTest extends TradeCardTestBase {

    private JsonNode find(JsonNode list, String orderNo) {
        for (JsonNode n : list) {
            if (orderNo.equals(n.get("orderNo").asText())) {
                return n;
            }
        }
        return null;
    }

    @Test
    void listAndDetailWithMaskedCardsAndLogs() throws Exception {
        String ops = adminLogin("ops01");
        String user = "ao-detail-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        long orderId = orderIdOf(orderNo);
        long cardId = cardsOf(orderNo).get(0).id();
        String fullNo = card(cardId).getCardNo();

        // 列表
        JsonNode page = data(get("/api/v1/admin/orders?pageSize=100", ops));
        JsonNode mine = find(page.get("list"), orderNo);
        assertThat(mine).isNotNull();
        assertThat(mine.get("bizName").asText()).isEqualTo("购卡");
        assertThat(mine.get("cardQty").asInt()).isEqualTo(1);
        assertThat(mine.get("payAmount").asText()).isEqualTo("49.00");
        assertThat(mine.get("payChannel").asText()).isEqualTo("mock");
        assertThat(mine.get("orderStatus").asInt()).isEqualTo(1);
        assertThat(mine.get("orderStatusName").asText()).isEqualTo("已支付");
        assertThat(mine.get("cardStatus").asInt()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(mine.get("cardStatusName").asText()).isEqualTo("待实名");
        assertThat(mine.get("channelName").asText()).isEqualTo("学生");
        assertThat(mine.get("refundStatus").asInt()).isZero();
        assertThat(page.toString()).doesNotContain(fullNo);

        // 筛选（先做不依赖实名的筛选）
        assertThat(find(data(get("/api/v1/admin/orders?orderNo=" + orderNo, ops)).get("list"), orderNo)).isNotNull();
        assertThat(data(get("/api/v1/admin/orders?orderNo=DD0000000000000", ops)).get("total").asLong()).isZero();
        assertThat(find(data(get("/api/v1/admin/orders?channelType=3", ops)).get("list"), orderNo)).isNotNull();
        assertThat(find(data(get("/api/v1/admin/orders?cardStatus=0", ops)).get("list"), orderNo)).isNotNull();
        assertThat(data(get("/api/v1/admin/orders?cardStatus=3&orderNo=" + orderNo, ops)).get("total").asLong()).isZero();
        assertThat(find(data(get("/api/v1/admin/orders?payType=mock", ops)).get("list"), orderNo)).isNotNull();
        assertThat(data(get("/api/v1/admin/orders?payType=wechat", ops)).get("total").asLong()).isZero();
        assertThat(find(data(get("/api/v1/admin/orders?startTime=2000-01-01 00:00:00", ops)).get("list"), orderNo)).isNotNull();
        assertThat(data(get("/api/v1/admin/orders?endTime=2000-01-01 00:00:00", ops)).get("total").asLong()).isZero();
        // 手机尾号：先实名
        data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "学生", "idCardNo", newIdCard(),
                "mobile", "13911000001", "authAgreed", true, "agreementAgreed", true, "requestId", "rn-" + tag()),
                userToken(user)));
        assertThat(data(get("/api/v1/admin/orders?mobileTail=0001", ops)).get("total").asLong())
                .isGreaterThanOrEqualTo(1);

        // 详情：卡号只给后 4 位；实名信息脱敏；操作日志只读 t_audit_log
        JsonNode d = data(get("/api/v1/admin/orders/" + orderNo, ops));
        assertThat(d.get("productName").asText()).isEqualTo("阳泉文旅权益年卡 2027");
        assertThat(d.get("noRefundConfirmed").asBoolean()).isTrue();
        assertThat(d.get("cards")).hasSize(1);
        assertThat(d.get("cards").get(0).get("cardNoTail").asText()).isEqualTo(fullNo.substring(fullNo.length() - 4));
        assertThat(d.get("cards").get(0).get("holderMask").asText()).isEqualTo("学 *");
        assertThat(d.get("cards").get(0).get("startDate")).isNull();
        assertThat(d.get("invoiceType").asInt()).isEqualTo(1);
        assertThat(d.hasNonNull("invoiceTitle")).isFalse(); // 个人发票、无抬头
        assertThat(d.toString()).doesNotContain(fullNo).doesNotContain("13911000001");
        // 操作日志只读 t_audit_log（target_type=order）；本订单没有后台操作时允许为空数组
        assertThat(d.get("logs")).isNotNull();
        // 无退款时退款字段为 0/无，不出现 refund 嵌套对象
        assertThat(d.get("refundStatus").asInt()).isZero();
        assertThat(d.get("refundTypeName").asText()).isEqualTo("无");
    }

    /** unopened=true：只看已支付未开卡的购卡订单（和工作台待办同一口径），已开卡的和未支付的都不出现。 */
    @Test
    void unopenedFilterKeepsOnlyPaidNotOpenedOrders() throws Exception {
        String ops = adminLogin("ops01");
        String tag = tag();
        String opened = buyAndPay("uo-open-" + tag, ruleIdOf(2), 1);
        String unpaid = buyOrder("uo-unpaid-" + tag, ruleIdOf(2), 1);
        // 已支付但还没开卡：把一张待支付单直接标成已支付（相当于支付事件还没处理）
        String notOpened = buyOrder("uo-noopen-" + tag, ruleIdOf(2), 1);
        inCommitted(() -> jdbc.update(
                "UPDATE t_order SET status = 1, pay_channel = 'mock', pay_time = NOW() WHERE order_no = ?", notOpened));
        assertThat(cardsOf(notOpened)).isEmpty();

        JsonNode page = data(get("/api/v1/admin/orders?unopened=true&pageSize=200", ops));
        assertThat(find(page.get("list"), notOpened)).isNotNull();
        assertThat(find(page.get("list"), opened)).isNull();
        assertThat(find(page.get("list"), unpaid)).isNull();
        // 不带参数：三张单都在
        JsonNode all = data(get("/api/v1/admin/orders?pageSize=200", ops));
        assertThat(find(all.get("list"), notOpened)).isNotNull();
        assertThat(find(all.get("list"), opened)).isNotNull();
        assertThat(find(all.get("list"), unpaid)).isNotNull();
    }

    @Test
    void roles() throws Exception {
        assertCode(get("/api/v1/admin/orders", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/orders", userToken("ao-user-" + tag())), ErrorCode.UNAUTHORIZED);
        // 财务也可看列表与详情
        assertThat(data(get("/api/v1/admin/orders?pageSize=1", adminLogin("fin01"))).get("list")).hasSize(1);
        assertCode(post("/api/v1/admin/orders/DD0000000000000/manual-open", null, adminLogin("fin01")), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/orders/DD0000000000000/offline-pay", Map.of(), adminLogin("fin01")), ErrorCode.FORBIDDEN);
    }
}
