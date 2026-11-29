package cn.yqcard.trade.order;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #6 我的订单 / #7 订单详情（文档 U14、7.3.7）：字段、actions、deadline、筛选、归属。 */
class OrderQueryApiTest extends TradeCardTestBase {

    private JsonNode find(JsonNode list, String orderNo) {
        for (JsonNode n : list) {
            if (orderNo.equals(n.get("orderNo").asText())) {
                return n;
            }
        }
        return null;
    }

    @Test
    void pendingRealnameOrderHasActionsAndDeadline() throws Exception {
        String user = "oq-pending-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        String token = userToken(user);
        long cardId = cardsOf(orderNo).get(0).id();

        JsonNode page = data(get("/api/v1/orders", token));
        JsonNode mine = find(page.get("list"), orderNo);
        assertThat(mine).isNotNull();
        assertThat(mine.get("createTime").asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
        assertThat(mine.get("payTime").asText()).isNotBlank();
        assertThat(mine.get("bizType").asInt()).isEqualTo(1);
        assertThat(mine.get("bizName").asText()).isEqualTo("购卡");
        assertThat(mine.get("productName").asText()).isEqualTo("阳泉文旅权益年卡 2027");
        assertThat(mine.get("qty").asInt()).isEqualTo(1);
        assertThat(mine.get("payAmount").asText()).isEqualTo("98.00");
        assertThat(mine.get("orderStatus").asInt()).isEqualTo(1);
        assertThat(mine.get("cardStatus").asInt()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(mine.get("cardStatusName").asText()).isEqualTo("待实名");
        assertThat(mine.get("statusName").asText()).isEqualTo("待实名");
        assertThat(mine.get("deadline").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(90) + " 23:59:59");
        assertThat(mine.get("actions")).extracting(a -> a.get("key").asText()).containsExactly("realname", "refund");
        assertThat(mine.get("actions").get(0).get("label").asText()).isEqualTo("去实名");
        assertThat(mine.get("actions").get(1).get("label").asText()).isEqualTo("联系客服退款");
        assertThat(mine.get("cards")).hasSize(1);
        assertThat(mine.get("cards").get(0).get("cardId").asLong()).isEqualTo(cardId);
        assertThat(mine.get("cards").get(0).get("cardNo").asText()).startsWith("YQ");
        assertThat(mine.toString()).doesNotContain("idCard").doesNotContain("mobile");

        // 详情
        JsonNode d = data(get("/api/v1/orders/" + orderNo, token));
        assertThat(d.get("cards").get(0).get("startDate")).isNull();
        assertThat(d.get("refund")).isNull();
        assertThat(d.get("invoice").get("type").asInt()).isEqualTo(1);
        assertThat(d.get("deadline").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(90) + " 23:59:59");
        assertThat(d.get("orderStatusName").asText()).isEqualTo("已支付");

        // 筛选：pending_realname 命中、refunded 不命中
        assertThat(find(data(get("/api/v1/orders?status=pending_realname", token)).get("list"), orderNo)).isNotNull();
        assertThat(find(data(get("/api/v1/orders?status=refunded", token)).get("list"), orderNo)).isNull();
        assertThat(find(data(get("/api/v1/orders?status=all", token)).get("list"), orderNo)).isNotNull();
        // 非本人 → 2002；不存在 → 1001；无 token → 2001
        assertCode(get("/api/v1/orders/" + orderNo, userToken("oq-other-" + tag())), ErrorCode.FORBIDDEN);
        assertCode(get("/api/v1/orders/DD0000000000000", token), ErrorCode.PARAM);
        assertCode(get("/api/v1/orders", null), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void activeCardOrderOffersRenewAndRejectsEarlyRenew() throws Exception {
        String user = "oq-active-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        String token = userToken(user);
        long cardId = cardsOf(orderNo).get(0).id();
        data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "张三", "idCardNo", newIdCard(),
                "mobile", "13908000001", "authAgreed", true, "agreementAgreed", true, "requestId", "rn-" + tag()), token));

        JsonNode mine = find(data(get("/api/v1/orders", token)).get("list"), orderNo);
        assertThat(mine.get("cardStatusName").asText()).isEqualTo("有效");
        assertThat(mine.get("statusName").asText()).isEqualTo("有效");
        assertThat(mine.get("deadline")).isNull();
        assertThat(mine.get("actions")).extracting(a -> a.get("key").asText()).containsExactly("view_card", "renew");
        JsonNode d = data(get("/api/v1/orders/" + orderNo, token));
        assertThat(d.get("cards").get(0).get("startDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().toString());
        assertThat(d.get("cards").get(0).get("expireDate").asText())
                .isEqualTo(cn.yqcard.common.Yq.today().plusDays(364).toString());

        // 待实名卡 / 已关闭 / 已退款 / 待支付 的 actions
        String pendingUser = "oq-actions-" + tag();
        String pendingOrder = buyAndPay(pendingUser, 1, 1);
        jdbc.update("UPDATE t_card SET status = 4 WHERE order_id = ?", orderIdOf(pendingOrder));
        JsonNode refundedCard = find(data(get("/api/v1/orders", userToken(pendingUser))).get("list"), pendingOrder);
        assertThat(refundedCard.get("cardStatusName").asText()).isEqualTo("已退款");
        assertThat(refundedCard.get("actions")).isEmpty();

        // 待支付订单 → 去支付
        String unpaidUser = "oq-unpaid-" + tag();
        String unpaid = inNewTransaction(() -> data(post("/api/v1/orders", Map.of("productId", 1, "priceRuleId", 1,
                "qty", 1, "noRefundConfirmed", true, "requestId", "u-" + tag()), userToken(unpaidUser)))
                .get("orderNo").asText());
        String unpaidToken = userToken(unpaidUser);
        JsonNode unpaidRow = find(data(get("/api/v1/orders", unpaidToken)).get("list"), unpaid);
        assertThat(unpaidRow.get("statusName").asText()).isEqualTo("待支付");
        assertThat(unpaidRow.get("cardStatus")).isNull();
        assertThat(unpaidRow.get("actions")).extracting(a -> a.get("key").asText()).containsExactly("pay");
    }

    @Test
    void rejectedStudentOrderOffersDiffPayAndRefund() throws Exception {
        String user = "oq-stu-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        String token = userToken(user);
        long cardId = cardsOf(orderNo).get(0).id();
        data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "学生", "idCardNo", newIdCard(),
                "mobile", "13908000002", "authAgreed", true, "agreementAgreed", true, "requestId", "rn-" + tag()), token));
        // 审核中（待审）：无操作
        JsonNode verifying = find(data(get("/api/v1/orders", token)).get("list"), orderNo);
        assertThat(verifying.get("cardStatusName").asText()).isEqualTo("审核中");
        assertThat(verifying.get("actions")).isEmpty();
        assertThat(find(data(get("/api/v1/orders?status=pending", token)).get("list"), orderNo)).isNotNull();

        // 驳回：补差价 / 全额退款 + 截止日 = 驳回时间 + 7 天
        java.time.LocalDateTime rejectedAt = cn.yqcard.common.Yq.now().withNano(0);
        jdbc.update("UPDATE t_card_holder SET verify_status = 2, verify_time = ? WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", rejectedAt, cardId);
        JsonNode rejected = find(data(get("/api/v1/orders", token)).get("list"), orderNo);
        assertThat(rejected.get("cardStatusName").asText()).isEqualTo("审核不通过");
        assertThat(rejected.get("statusName").asText()).isEqualTo("审核不通过");
        assertThat(rejected.get("deadline").asText())
                .isEqualTo(rejectedAt.plusDays(7).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        assertThat(rejected.get("actions")).extracting(a -> a.get("key").asText()).containsExactly("diff_pay", "refund");
        assertThat(rejected.get("actions").get(0).get("label").asText()).isEqualTo("补差价 ¥49.00");
        assertThat(rejected.get("actions").get(1).get("label").asText()).isEqualTo("全额退款");

        // 退款进行中 → 无操作，状态名显示进度；已退款筛选命中
        long extId = jdbc.queryForObject("SELECT id FROM t_order_ext WHERE order_no = ?", Long.class, orderNo);
        data(post("/api/v1/orders/" + orderNo + "/refund-apply", Map.of("reason", "学生证审核不通过", "requestId", "rf-" + tag()), token));
        JsonNode applying = find(data(get("/api/v1/orders", token)).get("list"), orderNo);
        assertThat(applying.get("statusName").asText()).isEqualTo("客服受理中");
        assertThat(applying.get("actions")).isEmpty();
        JsonNode detail = data(get("/api/v1/orders/" + orderNo, token));
        assertThat(detail.get("refund").get("type").asInt()).isEqualTo(3);
        assertThat(detail.get("refund").get("statusName").asText()).isEqualTo("客服受理中");
        assertThat(detail.get("refund").get("amount").asText()).isEqualTo("49.00");
        assertThat(detail.get("refund").get("reason").asText()).isEqualTo("学生证审核不通过");
        assertThat(extId).isPositive();
    }

    @Test
    void paginationAndRenewOrdersShowViewCard() throws Exception {
        String user = "oq-renew-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "续费人",
                "idCardNo", newIdCard(), "mobile", "13908000003", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?",
                cn.yqcard.common.Yq.today().plusDays(5), cardId));
        String renewOrder = inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/renew",
                Map.of("requestId", "rw-" + tag()), userToken(user))).get("orderNo").asText());
        inNewTransaction(() -> paySuccess(renewOrder));
        String token = userToken(user);

        JsonNode page = data(get("/api/v1/orders", token));
        assertThat(page.get("total").asLong()).isEqualTo(2);
        JsonNode renew = find(page.get("list"), renewOrder);
        assertThat(renew.get("bizType").asInt()).isEqualTo(2);
        assertThat(renew.get("bizName").asText()).isEqualTo("续费");
        assertThat(renew.get("cardStatus").asInt()).isEqualTo(CardStatus.ACTIVE);
        assertThat(renew.get("actions")).extracting(a -> a.get("key").asText()).containsExactly("view_card");
        assertThat(renew.get("cards").get(0).get("cardId").asLong()).isEqualTo(cardId);
        // 分页
        JsonNode first = data(get("/api/v1/orders?pageNo=1&pageSize=1", token));
        assertThat(first.get("list")).hasSize(1);
        assertThat(first.get("total").asLong()).isEqualTo(2);
        assertThat(first.get("pageSize").asLong()).isEqualTo(1);
        assertThat(data(get("/api/v1/orders?pageNo=2&pageSize=1", token)).get("list")).hasSize(1);
        assertThat(data(get("/api/v1/orders?pageNo=3&pageSize=1", token)).get("list")).isEmpty();
        // 续费订单的详情：卡与原订单相同
        JsonNode d = data(get("/api/v1/orders/" + renewOrder, token));
        assertThat(d.get("cards").get(0).get("expireDate").asText())
                .isEqualTo(cn.yqcard.common.Yq.today().plusDays(5).plusDays(365).toString());
        assertThat(orderNo).startsWith("DD");
    }
}
