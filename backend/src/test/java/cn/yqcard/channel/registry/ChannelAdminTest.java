package cn.yqcard.channel.registry;

import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台工会单位建档 / 编辑 / 列表（#85~#87）+ 敏感信息与审计检查。 */
class ChannelAdminTest extends ChannelTestBase {

    private static final String LIST = "/api/v1/admin/channels";

    @Test
    void createReturnsInviteCodeAndEncryptsMobile() throws Exception {
        String token = operatorToken();
        JsonNode data = data(post(LIST, Map.of(
                "channelName", "阳泉市总工会",
                "contactName", "李红",
                "contactMobile", "13800110001"), token));
        assertThat(data.get("id").asLong()).isPositive();
        assertThat(data.get("inviteCode").asText()).matches("^YQGH\\d{3,}$");
        assertThat(data.get("entryUrl").asText()).endsWith("/gh/" + data.get("inviteCode").asText());

        long id = data.get("id").asLong();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM t_channel WHERE id = ?", id);
        assertThat((String) row.get("contact_mobile")).isNotEqualTo("13800110001");
        assertThat((String) row.get("contact_mobile_tail")).isEqualTo("0001");
        assertThat(crypto.decrypt((String) row.get("contact_mobile"))).isEqualTo("13800110001");
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(1);
        assertThat(((Number) row.get("unit_type")).intValue()).isEqualTo(1);

        Integer audits = count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_create' AND target_id = ?",
                String.valueOf(id));
        assertThat(audits).isEqualTo(1);
        String afterJson = jdbc.queryForObject(
                "SELECT after_json FROM t_audit_log WHERE action = 'channel_create' AND target_id = ?",
                String.class, String.valueOf(id));
        assertThat(afterJson).doesNotContain("13800110001");
        assertThat(afterJson).contains("138 **** 0001");
    }

    @Test
    void createRejectsDuplicateInvalidOrMissingFields() throws Exception {
        String token = operatorToken();
        data(post(LIST, Map.of("channelName", "单位A", "contactName", "张一", "contactMobile", "13800110002"), token));

        assertCode(post(LIST, Map.of("channelName", "单位B", "contactName", "张二", "contactMobile", "13800110002"),
                token), ErrorCode.PARAM);
        assertThat(msg(post(LIST, Map.of("channelName", "单位B", "contactName", "张二", "contactMobile", "13800110002"),
                token))).contains("已建档");

        assertCode(post(LIST, Map.of("channelName", "单位C", "contactName", "张三", "contactMobile", "123"), token),
                ErrorCode.PARAM);
        assertCode(post(LIST, Map.of("contactName", "张四", "contactMobile", "13800110003"), token), ErrorCode.PARAM);
    }

    @Test
    void listReturnsMaskedMobileAndOrderCount() throws Exception {
        String token = operatorToken();
        long idA = data(post(LIST, Map.of("channelName", "单位甲", "contactName", "陈甲", "contactMobile", "13800110004"),
                token)).get("id").asLong();
        long idB = data(post(LIST, Map.of("channelName", "单位乙", "contactName", "陈乙", "contactMobile", "13800110005"),
                token)).get("id").asLong();
        jdbc.update("INSERT INTO t_channel_order (order_no, channel_id, channel_name, product_id, card_qty,"
                        + " unit_price, total_amount, deliver_mode, source, status) VALUES (?, ?, ?, 1, 100, 93.00,"
                        + " 9300.00, 1, 1, 1)",
                "GHTEST" + idA, idA, "单位甲");
        jdbc.update("INSERT INTO t_channel_order (order_no, channel_id, channel_name, product_id, card_qty,"
                        + " unit_price, total_amount, deliver_mode, source, status) VALUES (?, ?, ?, 1, 100, 93.00,"
                        + " 9300.00, 1, 1, 1)",
                "GHTEST2" + idA, idA, "单位甲");

        JsonNode page = data(get(LIST + "?pageSize=50", token));
        assertThat(page.get("total").asLong()).isGreaterThanOrEqualTo(2);
        JsonNode mine = findChannel(page, idA);
        assertThat(mine.get("contactMobileMask").asText()).isEqualTo("138 **** 0004");
        assertThat(mine.get("contactMobileMask").asText()).doesNotContain("13800110004");
        assertThat(mine.get("orderCount").asLong()).isEqualTo(2);
        assertThat(mine.get("entryUrl").asText()).endsWith("/gh/" + mine.get("inviteCode").asText());
        assertThat(findChannel(page, idB).get("orderCount").asLong()).isZero();

        JsonNode disabledPage = data(get(LIST + "?status=0&pageSize=50", token));
        assertThat(findOrNull(disabledPage, idA)).isNull();
        JsonNode enabledPage = data(get(LIST + "?status=1&pageSize=50", token));
        assertThat(findOrNull(enabledPage, idA)).isNotNull();
    }

    @Test
    void updateChangesFieldsAndWritesAudit() throws Exception {
        String token = operatorToken();
        long id = data(post(LIST, Map.of("channelName", "单位丙", "contactName", "王丙", "contactMobile", "13800110006"),
                token)).get("id").asLong();
        long other = data(post(LIST, Map.of("channelName", "单位丁", "contactName", "王丁", "contactMobile", "13800110007"),
                token)).get("id").asLong();

        data(put(LIST + "/" + id,
                Map.of("channelName", "单位丙改", "status", 0), token));
        Map<String, Object> row = jdbc.queryForMap("SELECT channel_name, status FROM t_channel WHERE id = ?", id);
        assertThat(row.get("channel_name")).isEqualTo("单位丙改");
        assertThat(((Number) row.get("status")).intValue()).isZero();

        // 停用的单位可以再启用；改成别人的手机号要拒绝
        data(put(LIST + "/" + id, Map.of("status", 1), token));
        assertCode(put(LIST + "/" + id, Map.of("contactMobile", "13800110007"), token), ErrorCode.PARAM);

        Integer audits = count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_update' AND target_id = ?",
                String.valueOf(id));
        assertThat(audits).isEqualTo(2);
        String afterJson = jdbc.queryForObject(
                "SELECT after_json FROM t_audit_log WHERE action = 'channel_update' AND target_id = ?"
                        + " ORDER BY id DESC LIMIT 1", String.class, String.valueOf(id));
        assertThat(afterJson).doesNotContain("13800110006");
        assertThat(count("SELECT COUNT(*) FROM t_channel WHERE id = ?", other)).isEqualTo(1);
    }

    @Test
    void roleAndAuthChecks() throws Exception {
        assertCode(get(LIST, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(LIST, userToken("chan-admin-u")), ErrorCode.UNAUTHORIZED);
        assertCode(get(LIST, channelToken(99999)), ErrorCode.UNAUTHORIZED);
        assertCode(get(LIST, financeToken()), ErrorCode.FORBIDDEN);
        assertThat(code(get(LIST, superAdminToken()))).isZero();
        assertThat(code(get(LIST, operatorToken()))).isZero();
    }

    private static JsonNode findChannel(JsonNode page, long id) {
        JsonNode found = findOrNull(page, id);
        assertThat(found).as("列表里应有单位 %s", id).isNotNull();
        return found;
    }

    private static JsonNode findOrNull(JsonNode page, long id) {
        for (JsonNode item : page.get("list")) {
            if (item.get("id").asLong() == id) {
                return item;
            }
        }
        return null;
    }
}
