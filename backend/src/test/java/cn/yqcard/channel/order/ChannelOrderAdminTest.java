package cn.yqcard.channel.order;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台代下单（#88）与收款确认（#89）；必测 #31 的前两步。 */
class ChannelOrderAdminTest extends ChannelTestBase {

    private static final String ADMIN_ORDERS = "/api/v1/admin/channel-orders";

    private long channelId;
    private long disabledChannelId;

    @BeforeEach
    void createUnits() {
        channelId = insertChannel("阳泉市总工会", "李红", "13500010001", 1);
        disabledChannelId = insertChannel("停用单位", "赵六", "13500010002", 0);
    }

    private Map<String, Object> adminOrderBody(long channelId, int qty) {
        return Map.of("channelId", channelId, "productId", 1, "cardQty", qty, "deliverMode", 1,
                "contractFileUrl", "/files/offline-contract.pdf", "remark", "合同号 HT-2026-001", "requestId", "req-1");
    }

    @Test
    void createByAdminMatchesTierPriceAndWritesAudit() throws Exception {
        String operator = operatorToken();
        JsonNode data = data(post(ADMIN_ORDERS, adminOrderBody(channelId, 10000), operator));
        assertThat(data.get("orderNo").asText()).startsWith("GH");
        assertThat(data.get("status").asInt()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
        assertThat(new BigDecimal(data.get("unitPrice").asText()).compareTo(new BigDecimal("88.00"))).isZero();
        assertThat(new BigDecimal(data.get("totalAmount").asText()).compareTo(new BigDecimal("880000.00"))).isZero();

        JsonNode small = data(post(ADMIN_ORDERS, adminOrderBody(channelId, 200), operator));
        assertThat(new BigDecimal(small.get("unitPrice").asText()).compareTo(new BigDecimal("93.00"))).isZero();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_channel_order WHERE id = ?", data.get("id").asLong());
        assertThat(((Number) row.get("source")).intValue()).isEqualTo(ChannelStatus.SOURCE_ADMIN);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
        assertThat(row.get("channel_name")).isEqualTo("阳泉市总工会");
        assertThat(row.get("contract_file_url")).isEqualTo("/files/offline-contract.pdf");
        assertThat(row.get("remark")).isEqualTo("合同号 HT-2026-001");
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_order_create' AND target_id = ?",
                String.valueOf(data.get("id").asLong()))).isEqualTo(1);
    }

    @Test
    void createByAdminRejectsBadInput() throws Exception {
        String operator = operatorToken();
        assertCode(post(ADMIN_ORDERS, Map.of("channelId", channelId, "cardQty", 100, "deliverMode", 1, "requestId", "r"),
                operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS, Map.of("productId", 1, "cardQty", 100, "deliverMode", 1, "requestId", "r"),
                operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS, Map.of("channelId", channelId, "productId", 1, "cardQty", 100, "deliverMode", 1),
                operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS, Map.of("channelId", channelId, "productId", 1, "cardQty", 0, "deliverMode", 1,
                "requestId", "r"), operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS, Map.of("channelId", 999999, "productId", 1, "cardQty", 100, "deliverMode", 1,
                "requestId", "r"), operator), ErrorCode.PARAM);
        JsonNode disabled = post(ADMIN_ORDERS, adminOrderBody(disabledChannelId, 100), operator);
        assertCode(disabled, ErrorCode.PARAM);
        assertThat(msg(disabled)).contains("已停用");
        assertThat(count("SELECT COUNT(*) FROM t_channel_order")).isZero();
    }

    @Test
    void payConfirmMovesToExecutingOnce() throws Exception {
        String operator = operatorToken();
        long id = data(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), operator)).get("id").asLong();

        JsonNode confirmed = data(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", "9300.00", "voucherUrl", "/files/voucher.jpg"),
                operator));
        assertThat(confirmed.get("ok").asBoolean()).isTrue();
        assertThat(confirmed.get("status").asInt()).isEqualTo(ChannelStatus.ORDER_EXECUTING);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_channel_order WHERE id = ?", id);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.ORDER_EXECUTING);
        assertThat(((Number) row.get("pay_status")).intValue()).isEqualTo(ChannelStatus.PAY_CONFIRMED);
        assertThat(((java.time.LocalDateTime) row.get("pay_time")).toString()).startsWith("2026-11-20T10:30");
        assertThat(((BigDecimal) row.get("pay_amount")).compareTo(new BigDecimal("9300.00"))).isZero();
        assertThat(row.get("pay_voucher")).isEqualTo("/files/voucher.jpg");
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_pay_confirm' AND target_id = ?",
                String.valueOf(id))).isEqualTo(1);

        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", "9300.00"), operator),
                ErrorCode.STATE_NOT_ALLOWED);
    }

    @Test
    void payConfirmRejectsDraftAndBadAmount() throws Exception {
        String operator = operatorToken();
        long draftId = insertChannelOrder(channelId, 1, 100, 1, 2, ChannelStatus.ORDER_DRAFT);
        assertCode(post(ADMIN_ORDERS + "/" + draftId + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", "9300.00"), operator),
                ErrorCode.STATE_NOT_ALLOWED);

        long id = data(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), operator)).get("id").asLong();
        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm", Map.of("payTime", "2026-11-20 10:30:00"), operator),
                ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm", Map.of("payAmount", "9300.00"), operator),
                ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", 0), operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "not-a-date", "payAmount", "9300.00"), operator), ErrorCode.PARAM);
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_channel_order WHERE id = ?", id).get("status"))
                .intValue()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
    }

    @Test
    void payConfirmRecordsShortfallInRemark() throws Exception {
        String operator = operatorToken();
        long id = data(post(ADMIN_ORDERS, Map.of("channelId", channelId, "productId", 1, "cardQty", 100,
                "deliverMode", 1, "remark", "合同号 HT-9", "requestId", "r"), operator)).get("id").asLong();
        data(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20", "payAmount", "9000.00"), operator));
        String remark = (String) jdbc.queryForMap("SELECT remark FROM t_channel_order WHERE id = ?", id).get("remark");
        assertThat(remark).startsWith("合同号 HT-9").contains("实收差额 300.00 元").contains("少收");
        assertThat(((java.time.LocalDateTime) jdbc.queryForMap("SELECT pay_time FROM t_channel_order WHERE id = ?", id)
                .get("pay_time")).toLocalDate()).isEqualTo(java.time.LocalDate.of(2026, 11, 20));
        // 系统不调卡量
        assertThat(((Number) jdbc.queryForMap("SELECT card_qty FROM t_channel_order WHERE id = ?", id).get("card_qty"))
                .intValue()).isEqualTo(100);
    }

    @Test
    void rolesAndAudience() throws Exception {
        long id = insertChannelOrder(channelId, 1, 100, 1, 2, ChannelStatus.ORDER_PENDING_PAY);
        String finance = financeToken();
        assertCode(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), finance), ErrorCode.FORBIDDEN);
        assertCode(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", "9300.00"), finance), ErrorCode.FORBIDDEN);
        assertCode(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), null), ErrorCode.UNAUTHORIZED);
        assertCode(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), userToken("x")), ErrorCode.UNAUTHORIZED);
        assertCode(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), channelToken(channelId)), ErrorCode.UNAUTHORIZED);

        String admin = superAdminToken();
        assertThat(code(post(ADMIN_ORDERS, adminOrderBody(channelId, 100), admin))).isZero();
        assertThat(code(post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-20 10:30:00", "payAmount", "9300.00"), admin))).isZero();
    }
}
