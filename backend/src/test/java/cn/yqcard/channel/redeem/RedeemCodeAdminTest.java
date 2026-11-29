package cn.yqcard.channel.redeem;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台生成兑换码（#90）与列表（#91）：生成算法、截止日、卡量上限、掩码、权限。 */
class RedeemCodeAdminTest extends ChannelTestBase {

    private static final String ADMIN_ORDERS = "/api/v1/admin/channel-orders";
    private static final int DEFAULT_LENGTH = 12;

    @Autowired
    private RedeemCodeService redeemCodeService;

    private long channelId;
    private String operator;

    @BeforeEach
    void setUp() throws Exception {
        channelId = insertChannel("阳泉市总工会", "李红", "13400010001", 1);
        operator = operatorToken();
    }

    @Test
    void generateRejectsUnpaidRosterModeAndMissingRequestId() throws Exception {
        long unpaid = insertChannelOrder(channelId, 1, 100, 1, 2, ChannelStatus.ORDER_PENDING_PAY);
        JsonNode unpaidBody = post(ADMIN_ORDERS + "/" + unpaid + "/codes", Map.of("requestId", "r"), operator);
        assertCode(unpaidBody, ErrorCode.PARAM);
        assertThat(msg(unpaidBody)).contains("付款确认");

        long roster = insertChannelOrder(channelId, 1, 100, 2, 2, ChannelStatus.ORDER_EXECUTING);
        JsonNode rosterBody = post(ADMIN_ORDERS + "/" + roster + "/codes", Map.of("requestId", "r"), operator);
        assertCode(rosterBody, ErrorCode.PARAM);
        assertThat(msg(rosterBody)).contains("名单开卡模式");

        long cancelled = insertChannelOrder(channelId, 1, 100, 1, 2, ChannelStatus.ORDER_CANCELLED);
        assertCode(post(ADMIN_ORDERS + "/" + cancelled + "/codes", Map.of("requestId", "r"), operator), ErrorCode.PARAM);

        long executing = insertChannelOrder(channelId, 1, 100, 1, 2, ChannelStatus.ORDER_EXECUTING);
        assertCode(post(ADMIN_ORDERS + "/" + executing + "/codes", Map.of(), operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + executing + "/codes", Map.of("qty", 10, "requestId", " "), operator),
                ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + 999999 + "/codes", Map.of("requestId", "r"), operator), ErrorCode.PARAM);
        assertThat(count("SELECT COUNT(*) FROM t_redeem_code")).isZero();
    }

    @Test
    void generateCreatesUniqueCodesWithDefaultExpiryAndRespectsCardQty() throws Exception {
        long orderId = insertChannelOrder(channelId, 1, 2500, 1, 2, ChannelStatus.ORDER_EXECUTING);

        JsonNode first = data(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("qty", 2000, "requestId", "r1"),
                operator));
        assertThat(first.get("generated").asInt()).isEqualTo(2000);
        assertThat(first.get("batchNo").asText()).isNotBlank().hasSizeLessThanOrEqualTo(20);

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT code, status, expire_time, product_id, batch_no FROM t_redeem_code WHERE channel_order_id = ?",
                orderId);
        assertThat(rows).hasSize(2000);
        Set<String> codes = new HashSet<>();
        LocalDateTime expectedExpiry = today().plusYears(1).withMonth(3).withDayOfMonth(31).atTime(23, 59, 59);
        for (Map<String, Object> row : rows) {
            String code = (String) row.get("code");
            codes.add(code);
            assertThat(code).hasSize(DEFAULT_LENGTH).matches("^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]+$");
            assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_UNUSED);
            assertThat(((LocalDateTime) row.get("expire_time"))).isEqualTo(expectedExpiry);
            assertThat(((Number) row.get("product_id")).longValue()).isEqualTo(1L);
            assertThat(row.get("batch_no")).isEqualTo(first.get("batchNo").asText());
        }
        assertThat(codes).hasSize(2000);
        assertThat(jdbc.queryForObject("SELECT redeem_expire_date FROM t_channel_order WHERE id = ?", LocalDate.class,
                orderId)).isEqualTo(today().plusYears(1).withMonth(3).withDayOfMonth(31));
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem_generate' AND target_id = ?",
                String.valueOf(orderId))).isEqualTo(1);

        // 卡量 2,500：已生成 2,000 后不传 qty → 补齐剩余 500
        JsonNode rest = data(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r2"), operator));
        assertThat(rest.get("generated").asInt()).isEqualTo(500);
        JsonNode over = post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r3"), operator);
        assertCode(over, ErrorCode.PARAM);
        assertThat(msg(over)).contains("超出卡量").contains("0 个");
        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("qty", 600, "requestId", "r4"), operator),
                ErrorCode.PARAM);
        assertThat(count("SELECT COUNT(*) FROM t_redeem_code WHERE channel_order_id = ?", orderId)).isEqualTo(2500);
    }

    @Test
    void generateHonoursExplicitExpiryDate() throws Exception {
        long orderId = insertChannelOrder(channelId, 1, 10, 1, 2, ChannelStatus.ORDER_EXECUTING);
        data(post(ADMIN_ORDERS + "/" + orderId + "/codes",
                Map.of("qty", 2, "redeemExpireDate", "2027-06-30", "requestId", "r"), operator));
        List<LocalDateTime> expiries = jdbc.queryForList(
                "SELECT expire_time FROM t_redeem_code WHERE channel_order_id = ?", LocalDateTime.class, orderId);
        assertThat(expiries).hasSize(2).allMatch(t -> t.equals(LocalDateTime.of(2027, 6, 30, 23, 59, 59)));
        assertThat(jdbc.queryForObject("SELECT redeem_expire_date FROM t_channel_order WHERE id = ?", LocalDate.class,
                orderId)).isEqualTo(LocalDate.of(2027, 6, 30));

        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes",
                Map.of("redeemExpireDate", "2020-01-01", "requestId", "r"), operator), ErrorCode.PARAM);
        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes",
                Map.of("redeemExpireDate", "not-a-date", "requestId", "r"), operator), ErrorCode.PARAM);
    }

    @Test
    void generateRegeneratesCodesThatCollideWithExistingOnes() throws Exception {
        long orderId = insertChannelOrder(channelId, 1, 10, 1, 2, ChannelStatus.ORDER_EXECUTING);
        String existing = insertCode(orderId);
        AtomicInteger calls = new AtomicInteger();
        redeemCodeService.setCodeSource(length -> calls.getAndIncrement() == 0 ? existing : randomCode());
        try {
            JsonNode result = data(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("qty", 3, "requestId", "r"),
                    operator));
            assertThat(result.get("generated").asInt()).isEqualTo(3);
        } finally {
            redeemCodeService.resetCodeSource();
        }
        List<String> codes = jdbc.queryForList("SELECT code FROM t_redeem_code WHERE channel_order_id = ?", String.class,
                orderId);
        assertThat(codes).hasSize(4);
        assertThat(new HashSet<>(codes)).hasSize(4);
        assertThat(codes).contains(existing);
    }

    @Test
    void listReturnsMasksAndHonoursFilters() throws Exception {
        long orderId = insertChannelOrder(channelId, 1, 10, 1, 2, ChannelStatus.ORDER_EXECUTING);
        String unusedA = insertCode(orderId);
        String used = insertCode(orderId);
        String voided = insertCode(orderId);
        jdbc.update("UPDATE t_redeem_code SET status = 1, card_id = 77, used_time = NOW() WHERE code = ?", used);
        jdbc.update("UPDATE t_redeem_code SET status = 2, invalid_reason = '超兑换截止' WHERE code = ?", voided);

        JsonNode all = data(get(ADMIN_ORDERS + "/" + orderId + "/codes", operator));
        assertThat(all.get("total").asInt()).isEqualTo(3);
        Set<String> masks = new HashSet<>();
        for (JsonNode item : all.get("list")) {
            assertThat(item.get("codeMask").asText()).matches("^[A-Z2-9]{2}\\*{4}[A-Z2-9]{2}$");
            masks.add(item.get("codeMask").asText());
            assertThat(item.has("code")).isFalse();
        }
        assertThat(masks).hasSize(3);
        for (String code : List.of(unusedA, used, voided)) {
            assertThat(all.toString()).doesNotContain(code);
        }

        JsonNode usedOnly = data(get(ADMIN_ORDERS + "/" + orderId + "/codes?status=1", operator));
        assertThat(usedOnly.get("total").asInt()).isEqualTo(1);
        assertThat(usedOnly.get("list").get(0).get("cardId").asLong()).isEqualTo(77L);
        assertThat(usedOnly.get("list").get(0).get("usedTime").asText()).isNotBlank();

        JsonNode voidOnly = data(get(ADMIN_ORDERS + "/" + orderId + "/codes?status=2", operator));
        assertThat(voidOnly.get("list").get(0).get("invalidReason").asText()).isEqualTo("超兑换截止");

        JsonNode byKeyword = data(get(ADMIN_ORDERS + "/" + orderId + "/codes?keyword=" + unusedA.substring(0, 2),
                operator));
        assertThat(byKeyword.get("total").asInt()).isGreaterThanOrEqualTo(1);

        JsonNode paged = data(get(ADMIN_ORDERS + "/" + orderId + "/codes?pageNo=1&pageSize=2", operator));
        assertThat(paged.get("list").size()).isEqualTo(2);
        assertThat(paged.get("total").asInt()).isEqualTo(3);
        assertThat(paged.get("pageSize").asInt()).isEqualTo(2);
        assertCode(get(ADMIN_ORDERS + "/" + orderId + "/codes?status=9", operator), ErrorCode.PARAM);
        assertCode(get(ADMIN_ORDERS + "/" + 999999 + "/codes", operator), ErrorCode.PARAM);
    }

    @Test
    void rolesAndAudience() throws Exception {
        long orderId = insertChannelOrder(channelId, 1, 10, 1, 2, ChannelStatus.ORDER_EXECUTING);
        String finance = financeToken();
        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r"), finance), ErrorCode.FORBIDDEN);
        assertCode(get(ADMIN_ORDERS + "/" + orderId + "/codes", finance), ErrorCode.FORBIDDEN);
        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r"), null), ErrorCode.UNAUTHORIZED);
        assertCode(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r"), channelToken(channelId)),
                ErrorCode.UNAUTHORIZED);
        String admin = superAdminToken();
        assertThat(code(post(ADMIN_ORDERS + "/" + orderId + "/codes", Map.of("requestId", "r"), admin))).isZero();
        assertThat(code(get(ADMIN_ORDERS + "/" + orderId + "/codes", admin))).isZero();
    }

    private String insertCode(long orderId) {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        return code;
    }

}
