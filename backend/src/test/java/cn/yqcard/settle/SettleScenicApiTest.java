package cn.yqcard.settle;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 景区端结算对账（文档 4.2 V7，接口 #31~#36；必测用例 #24、#26）。
 * 只有景区管理员（role=2）能访问，且只能看本商户（商户 id 取 JWT）。
 */
class SettleScenicApiTest extends SettleTestSupport {

    private static final String BASE = "/api/v1/settle/statements";

    /** 挂了 3 条核销记录（其中 1 条已复核为不计费）、1 条封顶核减行的待确认结算单。 */
    private long seedRichStatement(int status, LocalDate deadline) {
        long statement = seedStatement(M_NIANGZIGUAN, lastMonthStr(), status, "25.00", 3);
        setDeadline(statement, deadline);
        long operator = seedVerifyAccount("m", "王检票", M_NIANGZIGUAN, 1);
        long r1 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00", 1, operator);
        long r2 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(6, 9), "25.00", 2, 0L);
        long r3 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(7, 9), "25.00", 3, 0L);
        attachRecords(statement, r1, r2, r3);
        markExclude(r3, true, "游客未入园");
        seedItem(statement, 1, r1, cardOf(r1), lastMonthDay(5, 9), "25.00", null);
        seedItem(statement, 1, r2, cardOf(r2), lastMonthDay(6, 9), "25.00", null);
        seedItem(statement, 1, r3, cardOf(r3), lastMonthDay(7, 9), "25.00", "后台补录");
        seedCapItem(statement, seedCard(), "-10.00", "单卡累计超封顶");
        return statement;
    }

    private long cardOf(long recordId) {
        return jdbc.queryForObject("SELECT card_id FROM t_verify_record WHERE id = ?", Long.class, recordId);
    }

    /** #31：只有景区管理员；只看本商户；草稿不可见；按月份倒序。 */
    @Test
    void listRequiresManagerRoleAndShowsOnlyOwnNonDraftStatements() throws Exception {
        long last = seedStatement(M_NIANGZIGUAN, lastMonthStr(), 1, "25.00");
        long earlier = seedStatement(M_NIANGZIGUAN, lastMonth().minusMonths(1).toString(), 3, "25.00");
        seedStatement(M_NIANGZIGUAN, lastMonth().minusMonths(2).toString(), 0, "25.00");
        long other = seedStatement(M_CANGSHAN, lastMonthStr(), 1, "25.00");

        assertCode(get(BASE, ticketToken(M_NIANGZIGUAN)), ErrorCode.FORBIDDEN);
        assertCode(get(BASE, null), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE, adminLogin("admin")), ErrorCode.UNAUTHORIZED);

        JsonNode mine = data(get(BASE, managerToken(M_NIANGZIGUAN)));
        assertThat(mine).hasSize(2);
        assertThat(mine.get(0).get("id").asLong()).isEqualTo(last);
        assertThat(mine.get(0).get("settleMonth").asText()).isEqualTo(lastMonthStr());
        assertThat(mine.get(0).get("verifyCount").asInt()).isEqualTo(2);
        assertMoney(mine.get(0).get("payableAmount").asText(), "50.00");
        assertThat(mine.get(0).get("status").asInt()).isEqualTo(1);
        assertThat(mine.get(0).get("statusName").asText()).isEqualTo("待确认");
        assertThat(mine.get(0).get("confirmDeadline").asText())
                .isEqualTo(lastMonth().plusMonths(1).atDay(10).toString());
        assertThat(mine.get(0).get("merchantId").asLong()).isEqualTo(M_NIANGZIGUAN);
        assertThat(mine.get(1).get("id").asLong()).isEqualTo(earlier);
        assertThat(mine.get(1).get("statusName").asText()).isEqualTo("已付款");

        JsonNode theirs = data(get(BASE, managerToken(M_CANGSHAN)));
        assertThat(theirs).hasSize(1);
        assertThat(theirs.get(0).get("id").asLong()).isEqualTo(other);
    }

    /** #32：全部字段 + 已撤销笔数；非本景区 / 草稿 2002。 */
    @Test
    void detailReturnsAllFieldsWithCancelledCount() throws Exception {
        long statement = seedStatement(M_NIANGZIGUAN, lastMonthStr(), 1, "25.00", 3);
        long cancelled = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(8, 9), "25.00");
        long cancelledPrev = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonth().minusMonths(1).atDay(8).atTime(9, 0),
                "25.00");
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id IN (?, ?)", cancelled, cancelledPrev);
        long draft = seedStatement(M_CANGSHAN, lastMonthStr(), 0, "25.00");

        JsonNode detail = data(get(BASE + "/" + statement, managerToken(M_NIANGZIGUAN)));
        assertThat(detail.get("id").asLong()).isEqualTo(statement);
        assertThat(detail.get("merchantName").asText()).isEqualTo(M_NIANGZIGUAN_NAME);
        assertThat(detail.get("version").asInt()).isEqualTo(1);
        assertThat(detail.get("verifyCount").asInt()).isEqualTo(3);
        assertMoney(detail.get("unitPrice").asText(), "25.00");
        assertMoney(detail.get("countAmount").asText(), "75.00");
        assertMoney(detail.get("adjustAmount").asText(), "0.00");
        assertMoney(detail.get("capDeduction").asText(), "0.00");
        assertMoney(detail.get("payableAmount").asText(), "75.00");
        assertThat(detail.get("status").asInt()).isEqualTo(1);
        assertThat(detail.get("statusName").asText()).isEqualTo("待确认");
        assertThat(detail.get("reviewRounds").asInt()).isZero();
        // 已撤销笔数只统计本月
        assertThat(detail.get("cancelledCount").asInt()).isEqualTo(1);

        assertCode(get(BASE + "/" + statement, managerToken(M_CANGSHAN)), ErrorCode.FORBIDDEN);
        assertCode(get(BASE + "/" + draft, managerToken(M_CANGSHAN)), ErrorCode.FORBIDDEN);
        assertCode(get(BASE + "/" + statement, ticketToken(M_NIANGZIGUAN)), ErrorCode.FORBIDDEN);
        assertCode(get(BASE + "/999999", managerToken(M_NIANGZIGUAN)), ErrorCode.PARAM);
    }

    /** #33：分页 20 条、可按类型过滤；带核销员、核销方式、是否计入结算。 */
    @Test
    void itemsArePaginatedAndAnnotated() throws Exception {
        long statement = seedRichStatement(1, Yq.today().plusDays(3));
        String manager = managerToken(M_NIANGZIGUAN);

        JsonNode page1 = data(get(BASE + "/" + statement + "/items?pageNo=1&pageSize=2", manager));
        assertThat(page1.get("total").asInt()).isEqualTo(4);
        assertThat(page1.get("pageNo").asInt()).isEqualTo(1);
        assertThat(page1.get("pageSize").asInt()).isEqualTo(2);
        assertThat(page1.get("list")).hasSize(2);
        JsonNode first = page1.get("list").get(0);
        assertThat(first.get("itemType").asInt()).isEqualTo(1);
        assertThat(first.get("itemName").asText()).isEqualTo("核销明细");
        assertThat(first.get("operatorName").asText()).isEqualTo("王检票");
        assertThat(first.get("verifyTypeName").asText()).isEqualTo("扫码");
        assertThat(first.get("cardNoTail").asText()).hasSize(4);
        assertThat(first.get("holderMask").asText()).isEqualTo("张 *");
        assertMoney(first.get("amount").asText(), "25.00");
        assertThat(first.get("included").asBoolean()).isTrue();
        assertThat(first.get("verifyTime").asText()).startsWith(lastMonthStr());

        JsonNode page2 = data(get(BASE + "/" + statement + "/items?pageNo=2&pageSize=2", manager));
        assertThat(page2.get("list")).hasSize(2);
        // 第三条核销明细已被复核为不计费；第四条是封顶核减行
        JsonNode excluded = page2.get("list").get(0);
        assertThat(excluded.get("included").asBoolean()).isFalse();
        assertThat(excluded.get("verifyTypeName").asText()).isEqualTo("后台补录");
        assertThat(excluded.get("operatorName").asText()).isEqualTo("后台补录");
        assertThat(excluded.get("remark").asText()).isEqualTo("后台补录");
        JsonNode capRow = page2.get("list").get(1);
        assertThat(capRow.get("itemType").asInt()).isEqualTo(3);
        assertThat(capRow.get("itemName").asText()).isEqualTo("封顶核减");
        assertMoney(capRow.get("amount").asText(), "-10.00");
        assertThat(capRow.get("included").asBoolean()).isFalse();
        assertThat(capRow.get("operatorName")).isNull();

        JsonNode caps = data(get(BASE + "/" + statement + "/items?itemType=3", manager));
        assertThat(caps.get("total").asInt()).isEqualTo(1);
        JsonNode reds = data(get(BASE + "/" + statement + "/items?itemType=2", manager));
        assertThat(reds.get("total").asInt()).isZero();
        assertCode(get(BASE + "/" + statement + "/items?itemType=9", manager), ErrorCode.PARAM);
        assertCode(get(BASE + "/" + statement + "/items", managerToken(M_CANGSHAN)), ErrorCode.FORBIDDEN);
    }

    /** #35：确认 → 已确认（confirm_type=1）；已确认 / 已付款 / 已逾期 7001；其它状态 7002。 */
    @Test
    void confirmMovesPendingToConfirmedAndRejectsClosedOrWrongState() throws Exception {
        long statement = seedRichStatement(1, Yq.today().plusDays(3));
        String manager = managerToken(M_NIANGZIGUAN);

        assertCode(post(BASE + "/" + statement + "/confirm", Map.of(), manager), ErrorCode.PARAM);
        assertCode(post(BASE + "/" + statement + "/confirm", Map.of("requestId", "c"), ticketToken(M_NIANGZIGUAN)),
                ErrorCode.FORBIDDEN);
        assertCode(post(BASE + "/" + statement + "/confirm", Map.of("requestId", "c"), managerToken(M_CANGSHAN)),
                ErrorCode.FORBIDDEN);

        JsonNode confirmed = data(post(BASE + "/" + statement + "/confirm", Map.of("requestId", "confirm-1"), manager));

        assertThat(confirmed.get("status").asInt()).isEqualTo(2);
        assertThat(confirmed.get("statusName").asText()).isEqualTo("已确认");
        assertThat(confirmed.get("confirmType").asInt()).isEqualTo(1);
        assertThat(confirmed.get("confirmTypeName").asText()).isEqualTo("主动确认");
        assertThat(confirmed.get("confirmTime").asText()).isNotBlank();
        Map<String, Object> row = statementRow(statement);
        assertThat(row.get("status")).isEqualTo(2);
        assertThat(row.get("confirm_type")).isEqualTo(1);
        // 审计：核销端账号操作
        List<Map<String, Object>> audits = auditLogs("confirm");
        assertThat(audits).hasSize(1);
        assertThat(((Number) audits.get(0).get("operator_type")).intValue()).isEqualTo(2);
        assertThat(((Number) audits.get(0).get("operator_id")).longValue()).isEqualTo(9000 + M_NIANGZIGUAN);
        assertThat(audits.get(0).get("operator_name").toString()).isEqualTo("核销员" + (9000 + M_NIANGZIGUAN));
        assertThat(audits.get(0).get("target_id")).isEqualTo(String.valueOf(statement));
        assertThat(audits.get(0).get("summary").toString()).contains("景区确认结算单 " + lastMonthStr());

        // 确认后不可再提异议 / 再确认：7001
        assertCode(post(BASE + "/" + statement + "/confirm", Map.of("requestId", "confirm-2"), manager),
                ErrorCode.STATEMENT_CLOSED);
        assertCode(post(BASE + "/" + statement + "/objection",
                Map.of("recordIds", List.of(1L), "reason", "确认后想反悔再提异议", "requestId", "o"), manager),
                ErrorCode.STATEMENT_CLOSED);

        // 已付款：7001；有异议 / 草稿：7002（草稿对景区不可见 → 2002）
        long paid = seedStatement(M_NIANGZIGUAN, lastMonth().minusMonths(1).toString(), 3, "25.00");
        assertCode(post(BASE + "/" + paid + "/confirm", Map.of("requestId", "c"), manager), ErrorCode.STATEMENT_CLOSED);
        long objection = seedStatement(M_CANGSHAN, lastMonthStr(), 4, "25.00");
        assertCode(post(BASE + "/" + objection + "/confirm", Map.of("requestId", "c"), managerToken(M_CANGSHAN)),
                ErrorCode.STATE_NOT_ALLOWED);
        long draft = seedStatement(M_CANGSHAN, lastMonth().minusMonths(1).toString(), 0, "25.00");
        assertCode(post(BASE + "/" + draft + "/confirm", Map.of("requestId", "c"), managerToken(M_CANGSHAN)),
                ErrorCode.FORBIDDEN);

        // 过了确认截止日：7001，页面提示「已逾期，系统已视为确认」
        long overdue = seedStatement(M_NIANGZIGUAN, lastMonth().minusMonths(2).toString(), 1, "25.00");
        setDeadline(overdue, Yq.today().minusDays(1));
        JsonNode late = post(BASE + "/" + overdue + "/confirm", Map.of("requestId", "c"), manager);
        assertCode(late, ErrorCode.STATEMENT_CLOSED);
        assertThat(msg(late)).contains("已视为确认");
        assertCode(post(BASE + "/" + overdue + "/objection",
                Map.of("recordIds", List.of(1L), "reason", "过了截止日还想提异议", "requestId", "o"), manager),
                ErrorCode.STATEMENT_CLOSED);
        // 截止日当天仍可确认
        long todayDeadline = seedStatement(M_NIANGZIGUAN, lastMonth().minusMonths(3).toString(), 1, "25.00");
        setDeadline(todayDeadline, Yq.today());
        assertThat(data(post(BASE + "/" + todayDeadline + "/confirm", Map.of("requestId", "c"), manager))
                .get("status").asInt()).isEqualTo(2);
    }

    /** #36：提异议 → 有异议，记录原因与记录 id，写审计，通知运营复核；校验见文档。 */
    @Test
    void objectionRecordsReasonAndIdsAndNotifiesOps() throws Exception {
        long statement = seedRichStatement(1, Yq.today().plusDays(3));
        String manager = managerToken(M_NIANGZIGUAN);
        long r2 = recordAtDay(6);

        JsonNode objected = data(post(BASE + "/" + statement + "/objection", Map.of(
                "recordIds", List.of(r2), "reason", "11-25 下午两笔系统显示核销，现场无对应游客", "requestId", "obj-1"), manager));

        assertThat(objected.get("status").asInt()).isEqualTo(4);
        assertThat(objected.get("statusName").asText()).isEqualTo("有异议");
        assertThat(objected.get("objectionReason").asText()).isEqualTo("11-25 下午两笔系统显示核销，现场无对应游客");
        assertThat(objected.get("objectionRecordIds")).hasSize(1);
        assertThat(objected.get("objectionRecordIds").get(0).asLong()).isEqualTo(r2);
        assertThat(objected.get("objectionTime").asText()).isNotBlank();
        Map<String, Object> row = statementRow(statement);
        assertThat(row.get("objection_record_ids")).isEqualTo("[" + r2 + "]");
        List<Map<String, Object>> audits = auditLogs("objection");
        assertThat(audits).hasSize(1);
        assertThat(((Number) audits.get(0).get("operator_type")).intValue()).isEqualTo(2);
        assertThat(audits.get(0).get("summary").toString()).contains("景区提异议：" + lastMonthStr());
        // 通知运营复核（运营告警通道）
        List<Map<String, Object>> alerts = notifyLogs("settle_objection");
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).get("channel")).isEqualTo("alert");
        assertThat(alerts.get(0).get("content").toString()).contains(M_NIANGZIGUAN_NAME).contains(lastMonthStr())
                .contains("现场无对应游客");

        // 已有异议再提：7002
        assertCode(post(BASE + "/" + statement + "/objection",
                Map.of("recordIds", List.of(r2), "reason", "再次提出异议试试看", "requestId", "obj-2"), manager),
                ErrorCode.STATE_NOT_ALLOWED);
    }

    @Test
    void objectionValidatesInput() throws Exception {
        long statement = seedRichStatement(1, Yq.today().plusDays(3));
        String manager = managerToken(M_NIANGZIGUAN);
        String url = BASE + "/" + statement + "/objection";
        long r2 = recordAtDay(6);

        assertCode(post(url, Map.of("reason", "原因够长了但缺少记录", "requestId", "o"), manager), ErrorCode.PARAM);
        assertCode(post(url, Map.of("recordIds", List.of(), "reason", "原因够长了但缺少记录", "requestId", "o"), manager),
                ErrorCode.PARAM);
        assertCode(post(url, Map.of("recordIds", List.of(r2), "reason", "太短", "requestId", "o"), manager), ErrorCode.PARAM);
        assertCode(post(url, Map.of("recordIds", List.of(r2), "reason", "长".repeat(201), "requestId", "o"), manager),
                ErrorCode.PARAM);
        assertCode(post(url, Map.of("recordIds", List.of(r2), "reason", "原因够长但没有幂等键"), manager), ErrorCode.PARAM);
        // 不属于本结算单的记录
        long outsider = seedVerifyRecord(seedCard(), M_GUANSHAN, lastMonthDay(9, 9), "18.00");
        assertCode(post(url, Map.of("recordIds", List.of(r2, outsider), "reason", "混入了一条别的景区的记录", "requestId", "o"),
                manager), ErrorCode.PARAM);
        assertCode(post(url, Map.of("recordIds", List.of(r2), "reason", "检票员不能提异议", "requestId", "o"),
                ticketToken(M_NIANGZIGUAN)), ErrorCode.FORBIDDEN);
        assertThat(statementRow(statement).get("status")).isEqualTo(1);
        assertThat(auditLogs("objection")).isEmpty();
    }

    /** #34：景区管理员下载对账明细（与后台同一格式，带「内部」水印）；检票员 / 别的景区 2002。 */
    @Test
    void scenicExportStreamsXlsxForOwnStatementOnly() throws Exception {
        long statement = seedRichStatement(2, Yq.today().plusDays(3));
        String manager = managerToken(M_NIANGZIGUAN);

        assertCode(get(BASE + "/" + statement + "/export", ticketToken(M_NIANGZIGUAN)), ErrorCode.FORBIDDEN);
        assertCode(get(BASE + "/" + statement + "/export", managerToken(M_CANGSHAN)), ErrorCode.FORBIDDEN);

        MvcResult result = getRaw(BASE + "/" + statement + "/export", manager);
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .contains("%E5%A8%98%E5%AD%90%E5%85%B3%E6%99%AF%E5%8C%BA_" + lastMonthStr() + "_v1_").endsWith(".xlsx");
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = readXlsx(result.getResponse().getContentAsByteArray())) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(5);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).startsWith("内部");
            assertThat(sheet.getRow(2).getCell(4).getStringCellValue()).isEqualTo("王检票");
            assertThat(sheet.getRow(5).getCell(0).getStringCellValue()).isEqualTo("封顶核减");
            assertThat(sheet.getRow(5).getCell(7).getNumericCellValue()).isEqualTo(-10.00);
        }
    }

    private long recordAtDay(int day) {
        return jdbc.queryForObject("SELECT id FROM t_verify_record WHERE verify_time = ?",
                Long.class, lastMonthDay(day, 9));
    }
}
