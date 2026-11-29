package cn.yqcard.trade.order;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #16 续费下单（文档 U11 / 5.7）：仅有效 / 已过期的本人已实名卡、到期前 30 天开放、续费价 = 市民价、不扣库存。 */
class RenewApiTest extends TradeCardTestBase {
    @Autowired
    OrderService orderService;

    /** 真实提交：购卡 + 支付 + 实名，并把到期日设为 daysToExpire（负数表示已过期且状态 2）。返回 cardId。 */
    private long activeCard(String user, int daysToExpire) throws Exception {
        String orderNo = buyAndPay(user, 1, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "续费人",
                "idCardNo", newIdCard(), "mobile", "13910000001", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        java.time.LocalDate expire = cn.yqcard.common.Yq.today().plusDays(daysToExpire);
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET expire_date = ?, status = ? WHERE id = ?", expire,
                daysToExpire < 0 ? 2 : 1, cardId));
        return cardId;
    }

    private JsonNode renew(long cardId, String user, String requestId) throws Exception {
        return inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/renew",
                Map.of("requestId", requestId), userToken(user))));
    }

    @Test
    void renewCreatesOrderWithCitizenPrice() throws Exception {
        String user = "rw-ok-" + tag();
        long cardId = activeCard(user, 10);
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        String requestId = "rw-" + tag();

        JsonNode d = renew(cardId, user, requestId);
        String orderNo = d.get("orderNo").asText();
        assertThat(orderNo).startsWith("DD");
        assertThat(d.get("payAmount").asText()).isEqualTo("98.00");
        assertThat(d.get("previewExpireDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(10).plusDays(365).toString());
        Map<String, Object> ext = jdbc.queryForMap("SELECT * FROM t_order_ext WHERE order_no = ?", orderNo);
        assertThat(ext.get("biz_type")).isEqualTo(2);
        assertThat(((Number) ext.get("card_id")).longValue()).isEqualTo(cardId);
        assertThat(((Number) ext.get("product_id")).longValue()).isEqualTo(1L);
        assertThat(ext.get("channel_type")).isEqualTo(2);
        assertThat(ext.get("price_rule_id")).isNull(); // 续费不扣库存
        assertThat(orderService.requireByNo(orderNo).getBizType()).isEqualTo(2);
        assertThat(orderService.requireByNo(orderNo).getStatus()).isEqualTo(OrderService.STATUS_UNPAID);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isEqualTo(soldBefore);
        // 同 requestId → 同一单；不同 requestId → 新单
        assertThat(renew(cardId, user, requestId).get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(renew(cardId, user, "rw2-" + tag()).get("orderNo").asText()).isNotEqualTo(orderNo);

        // 已过期：预览 = 今天 + 364
        String expiredUser = "rw-expired-" + tag();
        long expired = activeCard(expiredUser, -3);
        JsonNode e = renew(expired, expiredUser, "rw3-" + tag());
        assertThat(e.get("previewExpireDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(364).toString());
    }

    @Test
    void renewRejectsEarlyFrozenPendingOrForeign() throws Exception {
        String user = "rw-early-" + tag();
        long early = activeCard(user, 60);
        assertThat(msg(post("/api/v1/cards/" + early + "/renew", Map.of("requestId", "e1-" + tag()), userToken(user))))
                .isEqualTo("未到续费时间");
        // 冻结 → 1001
        String frozenUser = "rw-frozen-" + tag();
        long frozen = activeCard(frozenUser, 5);
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", frozen));
        assertThat(msg(post("/api/v1/cards/" + frozen + "/renew", Map.of("requestId", "e2-" + tag()),
                userToken(frozenUser)))).isEqualTo("该卡不可续费");
        // 待实名（未绑定实名）→ 2002；不存在 → 3001
        String pendingUser = "rw-pending-" + tag();
        String pendingOrder = buyAndPay(pendingUser, 1, 1);
        long pending = cardsOf(pendingOrder).get(0).id();
        assertCode(post("/api/v1/cards/" + pending + "/renew", Map.of("requestId", "e3-" + tag()),
                userToken(pendingUser)), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/cards/99999999/renew", Map.of("requestId", "e4-" + tag()),
                userToken(pendingUser)), ErrorCode.CARD_NOT_FOUND);
        // 非本人 → 2002；缺 requestId → 1001；无 token → 2001
        assertCode(post("/api/v1/cards/" + early + "/renew", Map.of("requestId", "e5-" + tag()),
                userToken("rw-other-" + tag())), ErrorCode.FORBIDDEN);
        assertThat(msg(post("/api/v1/cards/" + early + "/renew", Map.of(), userToken(user)))).contains("requestId");
        assertCode(post("/api/v1/cards/" + early + "/renew", Map.of("requestId", "e6-" + tag()), null),
                ErrorCode.UNAUTHORIZED);
        assertThat(card(early).getStatus()).isEqualTo(CardStatus.ACTIVE);
    }
}
