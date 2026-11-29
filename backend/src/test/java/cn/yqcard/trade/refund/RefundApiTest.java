package cn.yqcard.trade.refund;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 退款（文档 5.8 / 9.3 用例 20）：#8 申请 → 受理 → 财务审核发起退款（订单 3、卡 4、库存回补、通知、审计）/ 驳回；
 * TradeSpi 系统自动退款（幂等、未支付不动作、库存不减成负数）。
 */
class RefundApiTest extends TradeCardTestBase {
    @Autowired
    TradeSpi tradeSpi;
    @Autowired
    TradeRefundService refundService;

    private long extIdOf(String orderNo) {
        return jdbc.queryForObject("SELECT id FROM t_order_ext WHERE order_no = ?", Long.class, orderNo);
    }

    private int notifiesOf(String bizId, String channel) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE biz_id = ? AND channel = ?",
                Integer.class, bizId, channel);
    }

    @Test
    void applyForPendingRealnameOrder() throws Exception {
        String user = "rf-apply-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        String token = userToken(user);
        String requestId = "rf-" + tag();

        JsonNode d = data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "重复支付了两次", "requestId", requestId), token));
        assertThat(d.get("refundType").asInt()).isEqualTo(4);
        assertThat(d.get("refundTypeName").asText()).isEqualTo("客服受理的例外");
        assertThat(d.get("refundStatus").asInt()).isEqualTo(1);
        assertThat(d.get("refundStatusName").asText()).isEqualTo("客服受理中");
        Map<String, Object> ext = jdbc.queryForMap("SELECT * FROM t_order_ext WHERE order_no = ?", orderNo);
        assertThat(ext.get("refund_type")).isEqualTo(4);
        assertThat(ext.get("refund_status")).isEqualTo(1);
        assertThat(ext.get("refund_amount")).isNull();
        assertThat(ext.get("refund_reason")).isEqualTo("重复支付了两次");
        assertThat(ext.get("refund_apply_time")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_apply' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'refund_accepted' AND biz_id = ?",
                Integer.class, orderNo)).isEqualTo(1);

        // 再申请 → 5005；参数校验
        assertCode(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "又想退款了试试", "requestId", "rf2-" + tag()), token), ErrorCode.REFUND_PROCESSING);
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/refund-apply", Map.of("reason", "短", "requestId", "r"), token)))
                .contains("5~200");
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "x".repeat(201), "requestId", "r"), token))).contains("5~200");
        assertThat(msg(post("/api/v1/orders/" + orderNo + "/refund-apply", Map.of("reason", "合法的原因五个字以上"),
                token))).contains("requestId");
        // 已实名的卡 → 5004（重新申请场景：先驳回）
        jdbc.update("UPDATE t_order_ext SET refund_status = 5 WHERE order_no = ?", orderNo);
        long cardId = cardsOf(orderNo).get(0).id();
        data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "张三", "idCardNo", newIdCard(),
                "mobile", "13912000001", "authAgreed", true, "agreementAgreed", true, "requestId", "rn-" + tag()), token));
        assertCode(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "再申请一次看看", "requestId", "rf3-" + tag()), token), ErrorCode.REFUND_NOT_ALLOWED);
        // 非本人 → 2002；无 token → 2001
        assertCode(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "别人的订单退款", "requestId", "rf4-" + tag()), userToken("rf-other-" + tag())),
                ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "别人的订单退款", "requestId", "rf5-" + tag()), null), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void applyForStudentRejectedOrder() throws Exception {
        String user = "rf-stu-" + tag();
        String orderNo = buyAndPay(user, 4, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId + "/realname", Map.of("realName", "学生",
                "idCardNo", newIdCard(), "mobile", "13912000002", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user))));
        jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)", cardId);
        JsonNode d = data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "学生证被驳回，选择全额退款", "requestId", "s-" + tag()), userToken(user)));
        assertThat(d.get("refundType").asInt()).isEqualTo(3);
        assertThat(d.get("refundTypeName").asText()).isEqualTo("用户选择·学生证驳回后选退款");
        assertThat(jdbc.queryForObject("SELECT refund_amount FROM t_order_ext WHERE order_no = ?",
                java.math.BigDecimal.class, orderNo).compareTo(bd("49.00"))).isZero();
    }

    @Test
    void auditFlowAcceptApproveReject() throws Exception {
        String ops = adminLogin("ops01");
        String fin = adminLogin("fin01");
        String user = "rf-audit-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "开卡失败需要退款", "requestId", "a-" + tag()), userToken(user)));
        long extId = extIdOf(orderNo);
        long cardId = cardsOf(orderNo).get(0).id();
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);

        // fin01 调受理 → 2002；ops01 受理 → 2
        assertCode(post("/api/v1/admin/refunds/" + extId + "/accept", Map.of("remark", "同意"), fin), ErrorCode.FORBIDDEN);
        assertThat(msg(post("/api/v1/admin/refunds/" + extId + "/accept", Map.of(), ops))).isEqualTo("受理意见必填");
        JsonNode accepted = data(post("/api/v1/admin/refunds/" + extId + "/accept", Map.of("remark", "核实可退"), ops));
        assertThat(accepted.get("refundStatus").asInt()).isEqualTo(2);
        assertThat(accepted.get("refundStatusName").asText()).isEqualTo("待财务审核");
        assertThat(jdbc.queryForObject("SELECT refund_amount FROM t_order_ext WHERE id = ?", java.math.BigDecimal.class, extId)
                .compareTo(bd("98.00"))).isZero();
        // 状态不符 → 7002
        assertCode(post("/api/v1/admin/refunds/" + extId + "/accept", Map.of("remark", "again"), ops),
                ErrorCode.STATE_NOT_ALLOWED);
        // ops01 调审核 → 2002；fin01 审核 → 4
        assertCode(post("/api/v1/admin/refunds/" + extId + "/approve", null, ops), ErrorCode.FORBIDDEN);
        JsonNode approved = data(post("/api/v1/admin/refunds/" + extId + "/approve", null, fin));
        assertThat(approved.get("refundStatus").asInt()).isEqualTo(4);
        // 订单 3、卡 4、库存回补、out_refund_no、审计、通知
        assertThat(orderService.requireByNo(orderNo).getStatus()).isEqualTo(3);
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.REFUNDED);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(soldBefore - 1);
        String outNo = jdbc.queryForObject("SELECT refund_out_no FROM t_order_ext WHERE id = ?", String.class, extId);
        assertThat(outNo).isEqualTo("RF" + orderNo + "01");
        assertThat(jdbc.queryForObject("SELECT refund_finish_time FROM t_order_ext WHERE id = ?", Object.class, extId))
                .isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_accept' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_approve' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        // 订阅 + 短信（openid 查得到、实名手机尾号查不到 → 只有订阅）
        assertThat(notifiesOf(orderNo, "subscribe")).isGreaterThanOrEqualTo(1);
        // 已退款再受理 / 再审核 → 7002
        assertCode(post("/api/v1/admin/refunds/" + extId + "/accept", Map.of("remark", "x"), ops), ErrorCode.STATE_NOT_ALLOWED);
        assertCode(post("/api/v1/admin/refunds/" + extId + "/approve", null, fin), ErrorCode.STATE_NOT_ALLOWED);
    }

    @Test
    void rejectFlowAndListFilter() throws Exception {
        String ops = adminLogin("ops01");
        String user = "rf-rej-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "客服例外退款申请", "requestId", "rj-" + tag()), userToken(user)));
        long extId = extIdOf(orderNo);
        // reason 必填
        assertThat(msg(post("/api/v1/admin/refunds/" + extId + "/reject", Map.of(), ops))).isEqualTo("驳回原因必填");
        JsonNode rejected = data(post("/api/v1/admin/refunds/" + extId + "/reject",
                Map.of("reason", "不符合退款条件"), ops));
        assertThat(rejected.get("refundStatus").asInt()).isEqualTo(5);
        assertThat(rejected.get("refundStatusName").asText()).isEqualTo("已驳回");
        assertThat(jdbc.queryForObject("SELECT refund_reason FROM t_order_ext WHERE id = ?", String.class, extId))
                .isEqualTo("不符合退款条件");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_reject' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        // 未实名订单：只有订阅消息（没有手机尾号）
        assertThat(notifiesOf(orderNo, "subscribe")).isGreaterThanOrEqualTo(1);
        // 已驳回允许重新申请
        JsonNode again = data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                Map.of("reason", "补充材料后再次申请", "requestId", "rj2-" + tag()), userToken(user)));
        assertThat(again.get("refundStatus").asInt()).isEqualTo(1);
        // 列表筛选
        JsonNode page = data(get("/api/v1/admin/refunds?refundStatus=1&pageSize=100", ops));
        assertThat(page.findValuesAsText("id")).contains(String.valueOf(extId));
        JsonNode row = null;
        for (JsonNode n : page.get("list")) {
            if (n.get("id").asLong() == extId) {
                row = n;
            }
        }
        assertThat(row).isNotNull();
        assertThat(row.get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(row.has("holderMask")).isFalse(); // 未实名 → 字段不出现（non_null 序列化）
        assertThat(row.get("refundStatusName").asText()).isEqualTo("客服受理中");
        assertThat(row.get("payAmount").asText()).isEqualTo("98.00");
        assertThat(row.get("applyTime").asText()).isNotBlank();
        assertThat(data(get("/api/v1/admin/refunds?refundStatus=4", ops)).get("list").findValuesAsText("id"))
                .doesNotContain(String.valueOf(extId));
        // 财务可看列表
        assertThat(data(get("/api/v1/admin/refunds?pageSize=1", adminLogin("fin01"))).get("list")).isNotEmpty();
    }

    @Test
    void tradeSpiAutoRefund() throws Exception {
        // 生产里 card 的定时任务在无外层事务时调用 TradeSpi，每次调用自成事务；测试里同样放进已提交事务，
        // 避免测试事务持有 t_price_rule 行锁、阻塞后续已提交事务里的下单扣减
        // 待实名卡 → 自动退款：ext 4、订单 3、卡 4、库存回补
        String user2 = "rf-auto2-" + tag();
        String orderNo2 = buyAndPay(user2, 1, 1);
        long cardId2 = cardsOf(orderNo2).get(0).id();
        long order2 = orderIdOf(orderNo2);
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        inCommitted(() -> tradeSpi.autoRefundUnrealname(cardId2, order2));
        assertThat(card(cardId2).getStatus()).isEqualTo(CardStatus.REFUNDED);
        assertThat(orderService.requireByNo(orderNo2).getStatus()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo2))
                .isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT refund_type FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo2))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT refund_reason FROM t_order_ext WHERE order_no = ?", String.class, orderNo2))
                .contains("未实名");
        assertThat(jdbc.queryForObject("SELECT refund_out_no FROM t_order_ext WHERE order_no = ?", String.class, orderNo2))
                .isEqualTo("RF" + orderNo2 + "01");
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(soldBefore - 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_auto' AND target_id = ?",
                Integer.class, String.valueOf(order2))).isEqualTo(1);
        // 未实名订单只有订阅消息（无手机尾号）
        assertThat(notifiesOf(orderNo2, "subscribe")).isGreaterThanOrEqualTo(1);
        assertThat(notifiesOf(orderNo2, "sms")).isZero();
        // 幂等：重复调用不再退款、不再回补
        inCommitted(() -> tradeSpi.autoRefundUnrealname(cardId2, order2));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_auto' AND target_id = ?",
                Integer.class, String.valueOf(order2))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(soldBefore - 1);

        // 学生证驳回超期：卡须为「审核中且已驳回」才动作（守卫）
        String user3 = "rf-auto3-" + tag();
        String orderNo3 = buyAndPay(user3, 4, 1);
        long cardId3 = cardsOf(orderNo3).get(0).id();
        long order3 = orderIdOf(orderNo3);
        // 待实名的学生卡不动作
        inCommitted(() -> tradeSpi.autoRefundStudentRejected(cardId3, order3));
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo3))
                .isZero();
        inNewTransaction(() -> data(post("/api/v1/cards/" + cardId3 + "/realname", Map.of("realName", "学生",
                "idCardNo", newIdCard(), "mobile", "13912000013", "authAgreed", true, "agreementAgreed", true,
                "requestId", "rn-" + tag()), userToken(user3))));
        assertThat(card(cardId3).getStatus()).isEqualTo(CardStatus.VERIFYING);
        // 审核中但未驳回 → 不动作
        inCommitted(() -> tradeSpi.autoRefundStudentRejected(cardId3, order3));
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo3))
                .isZero();
        inNewTransaction(() -> jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", cardId3));
        int studentSoldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class);
        inCommitted(() -> tradeSpi.autoRefundStudentRejected(cardId3, order3));
        assertThat(jdbc.queryForObject("SELECT refund_type FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo3))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT refund_reason FROM t_order_ext WHERE order_no = ?", String.class, orderNo3))
                .contains("学生证驳回后 7 天未选择");
        assertThat(card(cardId3).getStatus()).isEqualTo(CardStatus.REFUNDED);
        assertThat(orderService.requireByNo(orderNo3).getStatus()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 4", Integer.class))
                .isEqualTo(Math.max(0, studentSoldBefore - 1));
        // 已实名的卡（有效）→ 未实名退款不动作
        inCommitted(() -> tradeSpi.autoRefundUnrealname(cardId3, order3));
        assertThat(card(cardId3).getStatus()).isEqualTo(CardStatus.REFUNDED);

        // 订单未支付 → 不动作（已提交事务里造：未支付订单 + 待实名卡）
        record Unpaid(String orderNo, long orderId, long cardId) {
        }
        Unpaid unpaid = inNewTransaction(() -> {
            long userId = userId("rf-auto4-" + tag());
            var order = newOrder(userId, 1, "98.00");
            jdbc.update("INSERT INTO t_order_ext (order_id, order_no, biz_type, product_id, price_rule_id, channel_type, "
                    + "card_qty, no_refund_confirmed, invoice_type) VALUES (?, ?, 1, 1, 1, 2, 1, 1, 1)",
                    order.getId(), order.getOrderNo());
            long cardId = cardSpi.createPendingCardsForOrder(order.getId(), 1, 2, 1).get(0);
            return new Unpaid(order.getOrderNo(), order.getId(), cardId);
        });
        inCommitted(() -> tradeSpi.autoRefundUnrealname(unpaid.cardId(), unpaid.orderId()));
        assertThat(card(unpaid.cardId()).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class,
                unpaid.orderNo())).isZero();
        // 退款单不存在 → 静默
        inCommitted(() -> tradeSpi.autoRefundUnrealname(99999999L, 99999999L));
    }

    @Test
    void releaseStockNeverGoesNegative() throws Exception {
        // 不新建价格规则（种子行数会被脚手架测试断言）：临时把市民规则的 sold_count 拨到 3，结束后恢复
        int original = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        inCommitted(() -> jdbc.update("UPDATE t_price_rule SET sold_count = 3 WHERE id = 1"));
        try {
            inCommitted(() -> tradeSpi.releaseStock(1, 2));
            assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isEqualTo(1);
            inCommitted(() -> tradeSpi.releaseStock(1, 999999));
            assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isZero();
            inCommitted(() -> tradeSpi.releaseStock(1, 0)); // qty 0 不动
            inCommitted(() -> tradeSpi.releaseStock(0, 1)); // 无规则（续费 / 补差价订单）不动
            assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class)).isZero();
        } finally {
            int restored = original;
            inCommitted(() -> jdbc.update("UPDATE t_price_rule SET sold_count = ? WHERE id = 1", restored));
        }
    }

    @Test
    void retryPendingRefundsUsesSameOutNo() throws Exception {
        // 先在已提交事务里把「待打款」的退款造出来（模拟微信调用失败后留下的状态），再做状态回拨与重试
        String user = "rf-retry-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        long extId = inNewTransaction(() -> {
            data(post("/api/v1/orders/" + orderNo + "/refund-apply",
                    Map.of("reason", "待打款的退款需要重试", "requestId", "rt-" + tag()), userToken(user)));
            long id = extIdOf(orderNo);
            data(post("/api/v1/admin/refunds/" + id + "/accept", Map.of("remark", "ok"), adminLogin("ops01")));
            data(post("/api/v1/admin/refunds/" + id + "/approve", null, adminLogin("fin01")));
            return id;
        });
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE id = ?", Integer.class, extId))
                .isEqualTo(4);
        // 构造：改回 3 并把 update_time 拨到 10 分钟前，重试任务把它补完（用同一 out_refund_no，幂等）
        inCommitted(() -> {
            jdbc.update("UPDATE t_order_ext SET refund_status = 3, refund_finish_time = NULL, "
                    + "update_time = ? WHERE id = ?", cn.yqcard.common.Yq.now().minusMinutes(10), extId);
            jdbc.update("UPDATE t_card SET status = 0 WHERE id = ?", cardId);
            jdbc.update("UPDATE t_order SET status = 1 WHERE order_no = ?", orderNo);
        });
        int soldBefore = jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class);
        int ok = inNewTransaction(refundService::retryPendingRefunds);
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE id = ?", Integer.class, extId))
                .isEqualTo(4);
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.REFUNDED);
        assertThat(orderService.requireByNo(orderNo).getStatus()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT refund_out_no FROM t_order_ext WHERE id = ?", String.class, extId))
                .isEqualTo("RF" + orderNo + "01"); // 同一个 out_refund_no
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_retry' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT sold_count FROM t_price_rule WHERE id = 1", Integer.class))
                .isEqualTo(Math.max(0, soldBefore - 1));
        assertThat(ok).isGreaterThanOrEqualTo(1);
        // 重跑：已完成的不再处理
        assertThat(inNewTransaction(refundService::retryPendingRefunds)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'refund_retry' AND target_id = ?",
                Integer.class, String.valueOf(orderIdOf(orderNo)))).isEqualTo(1);
    }

    @Test
    void autoRefundFromWaitPayIsPickedUpByRetry() throws Exception {
        // 自动退款在「微信调用失败」时保持待打款：这里验证 refund_status=3 的单子被重试任务补完
        String user = "rf-retry2-" + tag();
        String orderNo = buyAndPay(user, 1, 1);
        long cardId = cardsOf(orderNo).get(0).id();
        long orderId = orderIdOf(orderNo);
        inCommitted(() -> tradeSpi.autoRefundUnrealname(cardId, orderId));
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo))
                .isEqualTo(4);
        // 拨回待打款 + 超过宽限期，重试任务补完（卡与订单状态同步恢复）
        inCommitted(() -> {
            jdbc.update("UPDATE t_order_ext SET refund_status = 3, refund_finish_time = NULL, "
                    + "update_time = ? WHERE order_no = ?", cn.yqcard.common.Yq.now().minusMinutes(10), orderNo);
            jdbc.update("UPDATE t_card SET status = 0 WHERE id = ?", cardId);
            jdbc.update("UPDATE t_order SET status = 1 WHERE order_no = ?", orderNo);
        });
        inNewTransaction(refundService::retryPendingRefunds);
        assertThat(jdbc.queryForObject("SELECT refund_status FROM t_order_ext WHERE order_no = ?", Integer.class, orderNo))
                .isEqualTo(4);
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.REFUNDED);
        assertThat(orderService.requireByNo(orderNo).getStatus()).isEqualTo(3);
    }
}
