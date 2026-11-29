package cn.yqcard.channel.roster;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台代操作名单导入（#92）；必测 #31：代下单 → 收款登记 → 批量开卡。 */
class RosterImportAdminTest extends ChannelTestBase {

    private static final String ADMIN_ORDERS = "/api/v1/admin/channel-orders";

    private long channelId;
    private long orderId;
    private String operator;

    @BeforeEach
    void setUp() throws Exception {
        // 导入逐行 REQUIRES_NEW 提交，它要能看见单位与团购单：造数先提交
        channelId = inNewTransaction(() -> insertChannel("阳泉市总工会", "李红", "12900010001", 1));
        orderId = inNewTransaction(() -> insertChannelOrder(channelId, 1, 50, ChannelStatus.DELIVER_ROSTER,
                ChannelStatus.SOURCE_ADMIN, ChannelStatus.ORDER_EXECUTING));
        operator = operatorToken();
    }

    private static byte[] roster(int n) {
        List<List<Object>> all = new java.util.ArrayList<>();
        all.add(Arrays.asList("姓名", "手机号", "身份证号"));
        for (int i = 1; i <= n; i++) {
            all.add(Arrays.asList("职工" + "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨".charAt(i % 16)
                    + "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨".charAt((i / 16) % 16), String.format("1380002%04d", i),
                    validIdCard(String.format("14030319900101%03d", i))));
        }
        return xlsx(all);
    }

    @Test
    void operatorImportsOnBehalfOfUnion() throws Exception {
        JsonNode result = data(multipart(ADMIN_ORDERS + "/" + orderId + "/import", roster(3), "roster.xlsx", Map.of(),
                operator));
        assertThat(result.get("total").asInt()).isEqualTo(3);
        assertThat(result.get("success").asInt()).isEqualTo(3);
        assertThat(result.get("failed").asInt()).isZero();
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ? AND status = 1",
                orderId))).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_import' AND target_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
    }

    @Test
    void firstBatchFlowFromAdminOrderToCards() throws Exception {
        // 必测 #31：后台代下单 → 收款登记 → 批量开卡；卡的 start_date = 开卡日
        JsonNode created = inNewTransaction(() -> post(ADMIN_ORDERS, Map.of("channelId", channelId, "productId", 1,
                "cardQty", 20, "deliverMode", 2, "contractFileUrl", "/files/ht.pdf", "remark", "合同号 HT-001",
                "requestId", "req-31"), operator));
        long id = data(created).get("id").asLong();
        assertThat(data(created).get("status").asInt()).isEqualTo(ChannelStatus.ORDER_PENDING_PAY);
        JsonNode beforePay = multipart(ADMIN_ORDERS + "/" + id + "/import", roster(1), "roster.xlsx", Map.of(), operator);
        assertCode(beforePay, ErrorCode.PARAM);
        assertThat(msg(beforePay)).contains("付款确认");

        JsonNode confirmed = inNewTransaction(() -> post(ADMIN_ORDERS + "/" + id + "/pay-confirm",
                Map.of("payTime", "2026-11-26 09:00:00", "payAmount", "1860.00"), operator));
        assertThat(data(confirmed).get("status").asInt()).isEqualTo(ChannelStatus.ORDER_EXECUTING);

        JsonNode imported = data(multipart(ADMIN_ORDERS + "/" + id + "/import", roster(20), "roster.xlsx", Map.of(),
                operator));
        assertThat(imported.get("success").asInt()).isEqualTo(20);
        assertThat(imported.get("failed").asInt()).isZero();
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ? AND status = 1"
                + " AND source_type = 3 AND start_date = ? AND expire_date = ?", id, today(), today().plusDays(364))))
                .isEqualTo(20);
        assertThat(inNewTransaction(() -> ((Number) jdbc.queryForMap(
                "SELECT activated_count, status FROM t_channel_order WHERE id = ?", id).get("activated_count")).intValue()))
                .isEqualTo(20);
    }

    @Test
    void rolesAndAudience() throws Exception {
        byte[] file = roster(1);
        String finance = financeToken();
        assertCode(multipart(ADMIN_ORDERS + "/" + orderId + "/import", file, "roster.xlsx", Map.of(), finance),
                ErrorCode.FORBIDDEN);
        assertCode(multipart(ADMIN_ORDERS + "/" + orderId + "/import", file, "roster.xlsx", Map.of(), null),
                ErrorCode.UNAUTHORIZED);
        assertCode(multipart(ADMIN_ORDERS + "/" + orderId + "/import", file, "roster.xlsx", Map.of(),
                channelToken(channelId)), ErrorCode.UNAUTHORIZED);
        assertCode(multipartWithoutFile(ADMIN_ORDERS + "/" + orderId + "/import", Map.of(), operator), ErrorCode.PARAM);
        assertCode(multipart(ADMIN_ORDERS + "/" + 999999 + "/import", file, "roster.xlsx", Map.of(), operator),
                ErrorCode.PARAM);
        String admin = superAdminToken();
        assertThat(data(multipart(ADMIN_ORDERS + "/" + orderId + "/import", file, "roster.xlsx", Map.of(), admin))
                .get("success").asInt()).isEqualTo(1);
    }
}
