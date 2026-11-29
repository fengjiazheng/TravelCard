package cn.yqcard.platform.auditlog;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.PlatformStatsTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;

/** 审计日志查询（接口 #95，文档 4.4 B11）：按时间 / 操作人 / 动作 / 对象筛选，返回前兜底脱敏。 */
class AuditLogApiTest extends PlatformStatsTestBase {

    private static final String BASE = "/api/v1/admin/audit-logs";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private void seedLogs() {
        auditLog.logSystem("freeze", "card", 1L, "冻结原因：风险");
        auditLog.logSystem("pay", "statement", 77L, "登记付款 100.00");
        auditLog.log("cap_confirm", "statement", 77L,
                "{\"idCard\":\"140303199001011234\",\"mobile\":\"13812345678\",\"note\":\"DD2026112600031\"}",
                "{\"status\":1}", "财务确认封顶核减");
    }

    private static JsonNode row(JsonNode list, String action) {
        for (JsonNode node : list) {
            if (action.equals(node.get("action").asText())) {
                return node;
            }
        }
        throw new AssertionError("审计日志里没有动作 " + action + "：" + list);
    }

    private int total(String query, String token) throws Exception {
        return data(get(BASE + (query == null ? "" : "?" + query), token)).get("total").asInt();
    }

    @Test
    void pageFiltersByTimeOperatorActionAndTarget() throws Exception {
        String ops = adminLogin("ops01");
        // 启动时建默认后台账号也写了审计，所以只断言本用例新增的条数
        seedLogs();
        int baseline = total(null, ops) - 3;
        LocalDate today = Yq.today();

        JsonNode all = data(get(BASE + "?pageSize=1&pageNo=1", ops));
        assertThat(all.get("total").asInt()).isEqualTo(baseline + 3);
        assertThat(all.get("list")).hasSize(1);
        assertThat(all.get("pageNo").asInt()).isEqualTo(1);
        assertThat(all.get("pageSize").asInt()).isEqualTo(1);

        JsonNode byAction = data(get(BASE + "?action=freeze", ops));
        assertThat(byAction.get("total").asInt()).isEqualTo(1);
        JsonNode freeze = row(byAction.get("list"), "freeze");
        assertThat(freeze.get("targetType").asText()).isEqualTo("card");
        assertThat(freeze.get("targetId").asText()).isEqualTo("1");
        assertThat(freeze.get("operatorName").asText()).isEqualTo("system");
        assertThat(freeze.get("operatorType").asInt()).isEqualTo(3);
        assertThat(freeze.get("summary").asText()).isEqualTo("冻结原因：风险");
        assertThat(freeze.get("beforeJson")).isNull();
        assertThat(freeze.get("afterJson")).isNull();

        assertThat(total("targetType=statement", ops)).isEqualTo(2);
        assertThat(total("targetType=statement&targetId=77", ops)).isEqualTo(2);
        assertThat(total("targetId=999", ops)).isZero();
        // 系统操作人（operator_id = 0）：本用例 3 条（测试线程里没有登录态，log() 也记为系统）+ 启动时的默认账号审计
        assertThat(total("operatorId=0", ops)).isEqualTo(total("operatorId=0&targetType=admin_user", ops) + 3);

        // 时间：接受 yyyy-MM-dd、yyyy-MM-dd HH:mm:ss、ISO；只给日期时 endTime 取当天 23:59:59
        String day = today.toString();
        assertThat(total("startTime=" + day + "&endTime=" + day + "&action=freeze", ops)).isEqualTo(1);
        assertThat(total("startTime=" + today.atStartOfDay().format(DATE_TIME) + "&action=pay", ops)).isEqualTo(1);
        assertThat(total("startTime=" + today.atStartOfDay() + "&action=cap_confirm", ops)).isEqualTo(1);
        String yesterday = today.minusDays(1).toString();
        assertThat(total("startTime=" + yesterday + "&endTime=" + yesterday + "&targetType=statement", ops)).isZero();
        assertThat(total("startTime=" + yesterday + "&targetType=statement", ops)).isEqualTo(2);
        assertThat(total("endTime=" + yesterday + "&targetType=statement", ops)).isZero();
        assertCode(get(BASE + "?startTime=2026-13-99", ops), ErrorCode.PARAM);
        assertCode(get(BASE + "?endTime=yesterday", ops), ErrorCode.PARAM);

        // 角色与登录态：运营 / 财务 / 超管可查
        assertThat(total("action=freeze", adminLogin("fin01"))).isEqualTo(1);
        assertThat(total("action=freeze", adminLogin("admin"))).isEqualTo(1);
        assertCode(get(BASE, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, userToken("audit-user")), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, verifyToken(1, 1, 2)), ErrorCode.UNAUTHORIZED);
    }

    /** 文档 6.5：身份证、手机号禁止明文出现在接口返回值里；订单号等其它长数字不受影响。 */
    @Test
    void beforeAndAfterJsonAreMasked() throws Exception {
        seedLogs();

        JsonNode cap = row(data(get(BASE + "?action=cap_confirm", adminLogin("ops01"))).get("list"), "cap_confirm");

        String before = cap.get("beforeJson").asText();
        assertThat(before).contains("1403**********1234").contains("138****5678").contains("DD2026112600031");
        assertThat(before).doesNotContain("140303199001011234").doesNotContain("13812345678");
        assertThat(cap.get("afterJson").asText()).contains("\"status\": 1");
    }
}
