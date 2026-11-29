package cn.yqcard.channel.order;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 工会 H5 团购单（#39~#45）：阶梯价、提交、合同、发票、详情、列表、进度、本单位隔离（必测 #28）。 */
class ChannelOrderTest extends ChannelTestBase {

    private static final String ORDERS = "/api/v1/channel/orders";
    private static final String ADMIN_ORDERS = "/api/v1/admin/channel-orders";

    private long channelA;
    private long channelB;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void createUnits() {
        channelA = insertChannel("阳泉市总工会", "李红", "13600010001", 1);
        channelB = insertChannel("矿区总工会", "王强", "13600010002", 1);
        tokenA = channelToken(channelA);
        tokenB = channelToken(channelB);
    }

    @Test
    void createDraftMatchesTierPrice() throws Exception {
        JsonNode small = data(post(ORDERS, Map.of("cardQty", 500, "deliverMode", 1, "requestId", "r1"), tokenA));
        assertThat(small.get("orderNo").asText()).startsWith("GH");
        assertThat(new BigDecimal(small.get("unitPrice").asText()).compareTo(new BigDecimal("93.00"))).isZero();
        assertThat(new BigDecimal(small.get("totalAmount").asText()).compareTo(new BigDecimal("46500.00"))).isZero();
        assertThat(small.get("status").asInt()).isZero();

        JsonNode boundary = data(post(ORDERS, Map.of("cardQty", 9999, "deliverMode", 2, "requestId", "r2"), tokenA));
        assertThat(new BigDecimal(boundary.get("unitPrice").asText()).compareTo(new BigDecimal("93.00"))).isZero();
        JsonNode large = data(post(ORDERS, Map.of("cardQty", 10000, "deliverMode", 2, "requestId", "r3"), tokenA));
        assertThat(new BigDecimal(large.get("unitPrice").asText()).compareTo(new BigDecimal("88.00"))).isZero();
        assertThat(new BigDecimal(large.get("totalAmount").asText()).compareTo(new BigDecimal("880000.00"))).isZero();

        Map<String, Object> row = jdbc.queryForMap("SELECT source, status, pay_type, channel_id, channel_name FROM"
                + " t_channel_order WHERE id = ?", small.get("id").asLong());
        assertThat(((Number) row.get("source")).intValue()).isEqualTo(ChannelStatus.SOURCE_H5);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.ORDER_DRAFT);
        assertThat(((Number) row.get("pay_type")).intValue()).isEqualTo(ChannelStatus.PAY_TYPE_TRANSFER);
        assertThat(((Number) row.get("channel_id")).longValue()).isEqualTo(channelA);
        assertThat(row.get("channel_name")).isEqualTo("阳泉市总工会");
    }

    @Test
    void createRejectsBadQtyOrMissingFields() throws Exception {
        assertCode(post(ORDERS, Map.of("cardQty", 0, "deliverMode", 1, "requestId", "r"), tokenA), ErrorCode.PARAM);
        assertCode(post(ORDERS, Map.of("cardQty", 200001, "deliverMode", 1, "requestId", "r"), tokenA), ErrorCode.PARAM);
        assertThat(msg(post(ORDERS, Map.of("cardQty", 0, "deliverMode", 1, "requestId", "r"), tokenA)))
                .contains("卡量");
        assertCode(post(ORDERS, Map.of("cardQty", 100, "requestId", "r"), tokenA), ErrorCode.PARAM);
        assertCode(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 3, "requestId", "r"), tokenA), ErrorCode.PARAM);
        assertCode(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1), tokenA), ErrorCode.PARAM);
        assertCode(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "  "), tokenA), ErrorCode.PARAM);
        assertCode(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "r", "productId", 999), tokenA),
                ErrorCode.PARAM);
        assertThat(count("SELECT COUNT(*) FROM t_channel_order")).isZero();
    }

    @Test
    void submitRequiresContractAndCannotRepeat() throws Exception {
        long id = data(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "r"), tokenA))
                .get("id").asLong();

        assertCode(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s1"), tokenA), ErrorCode.PARAM);
        assertThat(msg(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s1"), tokenA))).contains("合同");
        assertCode(post(ORDERS + "/" + id + "/submit", Map.of(), tokenA), ErrorCode.PARAM);

        JsonNode contract = data(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/contract-a.pdf"), tokenA));
        assertThat(contract.get("contractFileUrl").asText()).isEqualTo("/files/contract-a.pdf");

        JsonNode submitted = data(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s2"), tokenA));
        assertThat(submitted.get("status").asInt()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
        assertCode(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s3"), tokenA), ErrorCode.PARAM);
        assertThat(msg(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s3"), tokenA))).contains("重复提交");
    }

    @Test
    void contractReplaceableUntilPayConfirmed() throws Exception {
        long id = data(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "r"), tokenA))
                .get("id").asLong();
        assertCode(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "  "), tokenA), ErrorCode.PARAM);
        data(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/contract-v1.pdf"), tokenA));
        // 待付款时替换合同成功
        data(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s"), tokenA));
        JsonNode replaced = data(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/contract-v2.pdf"), tokenA));
        assertThat(replaced.get("contractFileUrl").asText()).isEqualTo("/files/contract-v2.pdf");

        String operator = operatorToken();
        data(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:00:00", "payAmount", "9300.00"), operator));
        assertCode(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/contract-v3.pdf"), tokenA),
                ErrorCode.PARAM);
        assertThat(msg(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/contract-v3.pdf"), tokenA)))
                .contains("付款确认后不可替换合同");
    }

    @Test
    void invoiceValidationAndDetail() throws Exception {
        long id = data(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "r"), tokenA))
                .get("id").asLong();
        data(post(ORDERS + "/" + id + "/contract", Map.of("fileUrl", "/files/c.pdf"), tokenA));
        data(post(ORDERS + "/" + id + "/submit", Map.of("requestId", "s"), tokenA));

        JsonNode bad = post(ORDERS + "/" + id + "/invoice",
                Map.of("invoiceTitle", "阳泉市总工会", "invoiceTaxNo", "12345678", "invoiceType", 1), tokenA);
        assertCode(bad, ErrorCode.PARAM);
        assertThat(msg(bad)).contains("税号格式错误");
        assertCode(post(ORDERS + "/" + id + "/invoice",
                Map.of("invoiceTitle", "阳泉市总工会", "invoiceTaxNo", "91140100MA0XXXXXXX", "invoiceType", 3), tokenA),
                ErrorCode.PARAM);
        assertCode(post(ORDERS + "/" + id + "/invoice", Map.of("invoiceTaxNo", "91140100MA0XXXXXXX", "invoiceType", 1),
                tokenA), ErrorCode.PARAM);

        JsonNode ok = post(ORDERS + "/" + id + "/invoice",
                Map.of("invoiceTitle", "阳泉市总工会", "invoiceTaxNo", "91140100maxxxxxxxx", "invoiceType", 2), tokenA);
        assertThat(ok.get("code").asInt()).isZero();
        assertThat(ok.get("data").get("ok").asBoolean()).isTrue();

        JsonNode detail = data(get(ORDERS + "/" + id, tokenA));
        assertThat(detail.get("status").asInt()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
        assertThat(detail.get("statusName").asText()).isEqualTo("待付款");
        assertThat(detail.get("invoiceTitle").asText()).isEqualTo("阳泉市总工会");
        assertThat(detail.get("invoiceTaxNo").asText()).isEqualTo("91140100MAXXXXXXXX");
        assertThat(detail.get("invoiceType").asInt()).isEqualTo(ChannelStatus.INVOICE_NORMAL);
        assertThat(detail.get("invoiceTypeName").asText()).isEqualTo("普通发票");
        assertThat(detail.get("invoiceStatus").asInt()).isZero();
        assertThat(detail.get("payStatus").asInt()).isZero();
        assertThat(detail.get("payAccount").get("name").asText()).isNotBlank();
        assertThat(detail.get("payAccount").get("bank").asText()).isNotBlank();
        assertThat(detail.get("payAccount").get("account").asText()).isNotBlank();
        assertThat(detail.get("contractFileUrl").asText()).isEqualTo("/files/c.pdf");
        assertThat(detail.get("channelName").asText()).isEqualTo("阳泉市总工会");
        assertThat(detail.get("deliverModeName").asText()).isEqualTo("兑换码");
        assertThat(detail.get("sourceName").asText()).isEqualTo("工会 H5 自助下单");
        assertThat(new BigDecimal(detail.get("totalAmount").asText()).compareTo(new BigDecimal("9300.00"))).isZero();

        // 已开票后不能改
        jdbc.update("UPDATE t_channel_order SET invoice_status = 1 WHERE id = ?", id);
        assertCode(post(ORDERS + "/" + id + "/invoice",
                Map.of("invoiceTitle", "x", "invoiceTaxNo", "91140100MA0XXXXXXX", "invoiceType", 1), tokenA),
                ErrorCode.PARAM);
    }

    @Test
    void unionCanOnlySeeOwnOrders() throws Exception {
        long ownId = data(post(ORDERS, Map.of("cardQty", 100, "deliverMode", 1, "requestId", "r"), tokenA))
                .get("id").asLong();
        // 必测 #28：换一个单位 id 请求返回 2002
        assertCode(get(ORDERS + "/" + ownId, tokenB), ErrorCode.FORBIDDEN);
        assertCode(post(ORDERS + "/" + ownId + "/submit", Map.of("requestId", "s"), tokenB), ErrorCode.FORBIDDEN);
        assertCode(post(ORDERS + "/" + ownId + "/contract", Map.of("fileUrl", "/files/x.pdf"), tokenB),
                ErrorCode.FORBIDDEN);
        assertCode(post(ORDERS + "/" + ownId + "/invoice",
                Map.of("invoiceTitle", "x", "invoiceTaxNo", "91140100MA0XXXXXXX", "invoiceType", 1), tokenB),
                ErrorCode.FORBIDDEN);
        assertCode(get(ORDERS + "/" + ownId + "/progress", tokenB), ErrorCode.FORBIDDEN);

        assertCode(get(ORDERS + "/" + (ownId + 100000), tokenA), ErrorCode.PARAM);
        assertThat(msg(get(ORDERS + "/" + (ownId + 100000), tokenA))).contains("团购单不存在");
    }

    @Test
    void listShowsOwnOrdersWithStatusActions() throws Exception {
        long draft = insertChannelOrder(channelA, 1, 100, 1, 1, ChannelStatus.ORDER_DRAFT);
        long pending = insertChannelOrder(channelA, 1, 100, 1, 1, ChannelStatus.ORDER_PENDING_PAY);
        long executingCode = insertChannelOrder(channelA, 1, 100, 1, 2, ChannelStatus.ORDER_EXECUTING);
        long executingRoster = insertChannelOrder(channelA, 1, 100, 2, 2, ChannelStatus.ORDER_EXECUTING);
        long finished = insertChannelOrder(channelA, 1, 100, 1, 2, ChannelStatus.ORDER_FINISHED);
        long cancelled = insertChannelOrder(channelA, 1, 100, 1, 1, ChannelStatus.ORDER_CANCELLED);
        insertChannelOrder(channelB, 1, 100, 1, 1, ChannelStatus.ORDER_EXECUTING);

        JsonNode page = data(get(ORDERS + "?pageSize=50", tokenA));
        assertThat(page.get("total").asInt()).isEqualTo(6);
        assertThat(page.get("pageNo").asInt()).isEqualTo(1);
        assertThat(page.get("channel").get("id").asLong()).isEqualTo(channelA);
        assertThat(page.get("channel").get("channelName").asText()).isEqualTo("阳泉市总工会");
        assertThat(page.get("channel").get("contactName").asText()).isEqualTo("李 *");
        assertThat(page.toString()).doesNotContain("李红").doesNotContain("13600010001");

        assertThat(actionKeys(page, draft)).containsExactly("continue");
        assertThat(actionKeys(page, pending)).containsExactly("pay-info", "contract");
        assertThat(actionKeys(page, executingCode)).containsExactly("progress", "codes");
        assertThat(actionKeys(page, executingRoster)).containsExactly("progress", "import");
        assertThat(actionKeys(page, finished)).containsExactly("statement");
        assertThat(actionKeys(page, cancelled)).isEmpty();
        assertThat(item(page, draft).get("statusName").asText()).isEqualTo("待提交");
        assertThat(item(page, executingCode).get("deliverModeName").asText()).isEqualTo("兑换码");
        assertThat(item(page, executingRoster).get("deliverModeName").asText()).isEqualTo("名单开卡");
        assertThat(new BigDecimal(item(page, draft).get("totalAmount").asText()).compareTo(new BigDecimal("9300.00")))
                .isZero();

        JsonNode pageB = data(get(ORDERS + "?pageSize=50", tokenB));
        assertThat(pageB.get("total").asInt()).isEqualTo(1);
        assertThat(pageB.get("channel").get("channelName").asText()).isEqualTo("矿区总工会");
    }

    @Test
    void progressAggregatesCardsAndCodesInRealTime() throws Exception {
        int cardQty = 10;
        long orderId = insertChannelOrder(channelA, 1, cardQty, 1, 1, ChannelStatus.ORDER_EXECUTING);
        insertCard(orderId, null, 2, 1, 2);
        insertCard(orderId, null, 2, 1, 1);
        insertCard(orderId, null, 2, 0, 0);
        insertCard(orderId, null, 2, 6, 0);
        insertCard(orderId, null, 2, 3, 0);
        insertRedeemCode(randomCode(), orderId, 1, 0, endOfDay(tomorrow()));
        insertRedeemCode(randomCode(), orderId, 1, 0, endOfDay(tomorrow()));
        insertRedeemCode(randomCode(), orderId, 1, 1, endOfDay(tomorrow()));
        insertRedeemCode(randomCode(), orderId, 1, 2, endOfDay(tomorrow()));
        jdbc.update("UPDATE t_channel_order SET activated_count = 99 WHERE id = ?", orderId);

        JsonNode progress = data(get(ORDERS + "/" + orderId + "/progress", tokenA));
        assertThat(progress.get("cardQty").asInt()).isEqualTo(cardQty);
        assertThat(progress.get("activatedCount").asLong()).isEqualTo(3);
        assertThat(progress.get("voidCount").asLong()).isEqualTo(1);
        assertThat(progress.get("unactivatedCount").asLong()).isEqualTo(cardQty - 4);
        assertThat(progress.get("verifyCount").asLong()).isEqualTo(3);
        assertThat(new BigDecimal(progress.get("activationRate").asText()).compareTo(new BigDecimal("30.0"))).isZero();
        assertThat(progress.get("codesSummary").get("unused").asLong()).isEqualTo(2);
        assertThat(progress.get("codesSummary").get("used").asLong()).isEqualTo(1);
        assertThat(progress.get("codesSummary").get("invalid").asLong()).isEqualTo(1);

        long unpaid = insertChannelOrder(channelA, 1, cardQty, 1, 1, ChannelStatus.ORDER_PENDING_PAY);
        assertCode(get(ORDERS + "/" + unpaid + "/progress", tokenA), ErrorCode.PARAM);
    }

    @Test
    void channelRoutesRejectOtherAudiences() throws Exception {
        assertCode(get(ORDERS, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(ORDERS, userToken("h5-user")), ErrorCode.UNAUTHORIZED);
        assertCode(get(ORDERS, operatorToken()), ErrorCode.UNAUTHORIZED);
        assertCode(post(ORDERS, Map.of("cardQty", 1, "deliverMode", 1, "requestId", "r"), null), ErrorCode.UNAUTHORIZED);
    }

    private static List<String> actionKeys(JsonNode page, long id) {
        List<String> keys = new ArrayList<>();
        for (JsonNode action : item(page, id).get("actions")) {
            keys.add(action.get("key").asText());
        }
        return keys;
    }

    private static JsonNode item(JsonNode page, long id) {
        for (JsonNode item : page.get("list")) {
            if (item.get("id").asLong() == id) {
                return item;
            }
        }
        throw new AssertionError("列表里没有团购单 " + id + "：" + page);
    }
}
