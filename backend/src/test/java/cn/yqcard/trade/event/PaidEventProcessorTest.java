package cn.yqcard.trade.event;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.trade.TradeCardTestBase;
import cn.yqcard.trade.event.TradePaidEventProcessor.Outcome;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 支付成功事件（文档 3.2.1 / 5.1.4 / 9.3 用例 8、12、19）：开卡幂等、重复回调、续费、补差价激活 + 学生库存回补、
 * 卡状态拒绝、非卡业务订单。数据真实提交（事件在事务提交后发布）。
 */
class PaidEventProcessorTest extends TradeCardTestBase {
    @Autowired
    TradePaidEventProcessor processor;
    @Autowired
    OrderService orderService;

    private int audits(String action, String targetType, String targetId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = ? AND target_type = ? AND target_id = ?",
                Integer.class, action, targetType, targetId);
    }

    private int notifies(String scene, String bizId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                Integer.class, scene, bizId);
    }

    /** user 必须是尚未登录过的新名字：购卡 + 支付 + 实名全部真实提交，返回有效卡 id。 */
    private long committedActiveCard(String user, int channelType, String name, String id, String mobile) throws Exception {
        String orderNo = buyAndPay(user, ruleIdOf(channelType), 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of(
                "realName", name, "idCardNo", id, "mobile", mobile, "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        return cardId;
    }

    @Test
    void buyAndPayOpensPendingCardsOnlyOnce() throws Exception {
        String user = "pe-buy-" + tag();
        String orderNo = buyAndPay(user, 1, 2);
        long orderId = orderIdOf(orderNo);

        List<CardBrief> cards = cardsOf(orderNo);
        assertThat(cards).hasSize(2);
        assertThat(cards).extracting(CardBrief::status).containsOnly(CardStatus.PENDING_REALNAME);
        assertThat(cards).extracting(CardBrief::sourceType).containsOnly(CardStatus.SOURCE_SELF);
        assertThat(cards).extracting(CardBrief::channelType).containsOnly(CardStatus.CHANNEL_CITIZEN);
        for (CardBrief c : cards) {
            assertThat(c.cardNo()).matches("^YQ\\d{2}\\d{8}$");
            assertThat(c.realnameDeadline()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(90));
            assertThat(c.startDate()).isNull();
            assertThat(c.expireDate()).isNull();
            assertThat(c.orderId()).isEqualTo(orderId);
        }
        assertThat(audits("paid_event_done", "order", String.valueOf(orderId))).isEqualTo(1);
        assertThat(notifies("card_opened", orderNo)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = 'card_opened' AND biz_id = ?",
                String.class, orderNo)).contains("realnameDeadline=" + cn.yqcard.common.Yq.today().plusDays(90));

        // 同一订单再处理一次 → 不重复开卡（9.3 用例 12）
        Outcome again = processor.process(orderNo);
        assertThat(again.processed()).isFalse();
        assertThat(cardsOf(orderNo)).hasSize(2);
        // 重复支付回调 → 幂等（PayController 不再发事件）
        inNewTransaction(() -> paySuccess(orderNo));
        assertThat(cardsOf(orderNo)).hasSize(2);
        assertThat(notifies("card_opened", orderNo)).isEqualTo(1);
    }

    @Test
    void nonCardOrderIsSkipped() throws Exception {
        long userId = inNewTransaction(() -> userId("pe-noncard-" + tag()));
        String orderNo = inNewTransaction(() -> newOrder(userId, 1, "98.00").getOrderNo());
        inNewTransaction(() -> paySuccess(orderNo));
        assertThat(processor.process(orderNo).processed()).isFalse();
        assertThat(processor.process("DD0000000000000").processed()).isFalse();
    }

    @Test
    void renewOrderExtendsExpiry() throws Exception {
        String user = "pe-renew-" + tag();
        long cardId = committedActiveCard(user, 2, "续费人", newIdCard(), "13907000001");
        LocalDate original = cn.yqcard.common.Yq.today().plusDays(10);
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", original, cardId));
        String renewOrder = inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/renew",
                Map.of("requestId", "rw-" + tag()), userToken(user))).get("orderNo").asText());
        Map<String, Object> ext = jdbc.queryForMap("SELECT * FROM t_order_ext WHERE order_no = ?", renewOrder);
        assertThat(ext.get("biz_type")).isEqualTo(2);
        assertThat(((Number) ext.get("card_id")).longValue()).isEqualTo(cardId);
        assertThat(ext.get("price_rule_id")).isNull(); // 续费不扣库存
        assertThat(orderService.requireByNo(renewOrder).getPayAmount().compareTo(bd("98.00"))).isZero();

        inNewTransaction(() -> paySuccess(renewOrder));
        assertThat(card(cardId).getExpireDate()).isEqualTo(original.plusDays(365)); // 未过期：原到期日 + 365
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(notifies("renew_success", renewOrder)).isEqualTo(1);

        // 已过期续费：支付日 + 364
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET status = 2, expire_date = ? WHERE id = ?",
                cn.yqcard.common.Yq.today().minusDays(5), cardId));
        String second = inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/renew",
                Map.of("requestId", "rw2-" + tag()), userToken(user))).get("orderNo").asText());
        inNewTransaction(() -> paySuccess(second));
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(cardId).getExpireDate()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(364));
    }

    @Test
    void diffPayOrderActivatesCardAndReleasesStudentStock() throws Exception {
        String user = "pe-diff-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of(
                "realName", "学生", "idCardNo", newIdCard(), "mobile", "13907000002", "authAgreed", true,
                "agreementAgreed", true, "requestId", "rn-" + tag()), userToken(user))));
        inNewTransaction(() -> jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", cardId));
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VERIFYING);
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class);

        String diffOrder = inNewTransaction(() -> data(post("/api/v1/orders/" + orderNo + "/diff-pay",
                Map.of("requestId", "dp-" + tag()), userToken(user))).get("orderNo").asText());
        assertThat(orderService.requireByNo(diffOrder).getPayAmount().compareTo(bd("49.00"))).isZero();
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class)).isEqualTo(soldBefore);

        inNewTransaction(() -> paySuccess(diffOrder));
        CardEntity c = card(cardId);
        assertThat(c.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(c.getChannelType()).isEqualTo(CardStatus.CHANNEL_CITIZEN);
        assertThat(c.getStartDate()).isEqualTo(cn.yqcard.common.Yq.today());
        assertThat(c.getExpireDate()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(364));
        assertThat(cardSpi.findById(cardId).orElseThrow().holderVerifyStatus()).isEqualTo(CardStatus.VERIFY_PASSED);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class))
                .isEqualTo(soldBefore - 1); // 学生卡转为市民卡，回补学生名额
        assertThat(notifies("card_activated", diffOrder)).isEqualTo(1);
        assertThat(audits("paid_event_done", "order", String.valueOf(orderIdOf(diffOrder)))).isEqualTo(1);
    }

    @Test
    void cardStateRejectionIsMarkedDoneAndAlerted() throws Exception {
        String user = "pe-reject-" + tag();
        long cardId = committedActiveCard(user, 2, "冻结人", newIdCard(), "13907000003");
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?",
                cn.yqcard.common.Yq.today().plusDays(5), cardId));
        String renewOrder = inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/renew",
                Map.of("requestId", "rw-" + tag()), userToken(user))).get("orderNo").asText());
        // 支付前把卡冻结 → 续费被拒绝（7002）
        inNewTransaction(() -> jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", cardId));
        JsonNode paid = inNewTransaction(() -> paySuccess(renewOrder));
        assertThat(paid.get("code").asInt()).isZero(); // 回调返回不受影响
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'paid_event_done' AND target_id = ? "
                + "AND summary LIKE 'rejected code=7002%'", Integer.class, String.valueOf(orderIdOf(renewOrder)))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE channel = 'alert' AND scene = 'open_card_failed' "
                + "AND content LIKE ?", Integer.class, "%orderNo=" + renewOrder + "%")).isEqualTo(1);
        // 已标记完成：补开任务不会再处理
        assertThat(processor.process(renewOrder).processed()).isFalse();
    }
}
