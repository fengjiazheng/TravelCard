package cn.yqcard.settle;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 后台结算流转（接口 #81~#84；必测用例 #21、#23、#25）：
 * 确认封顶核减 → 红字冲减重出单 → 登记付款 → 导出。
 */
class SettleAdminFlowTest extends SettleTestSupport {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 超封顶的卡：娘子关 25（5 日）、藏山 25（12 日）、娘子关 25（19 日）→ 娘子关建议核减 25.00。 */
    private long seedOverCapCard() {
        long card = seedCard();
        seedVerifyRecord(card, M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        seedVerifyRecord(card, M_CANGSHAN, lastMonthDay(12, 9), "25.00");
        seedVerifyRecord(card, M_NIANGZIGUAN, lastMonthDay(19, 9), "25.00");
        return card;
    }

    private static long id(JsonNode node) {
        return node.get("id").asLong();
    }

    /** #81 正常路径：草稿 → 待确认，追加封顶核减行，写审计，通知景区，景区端此时才看得到。 */
    @Test
    void confirmCapMovesDraftToPendingAppendsRowsAndNotifies() throws Exception {
        String month = lastMonthStr();
        long overCap = seedOverCapCard();
        long normal = seedCard();
        seedVerifyRecord(normal, M_NIANGZIGUAN, lastMonthDay(3, 9), "25.00");
        long statement = generateFor(M_NIANGZIGUAN, month);
        String manager = managerToken(M_NIANGZIGUAN);
        String fin = adminLogin("fin01");

        // 必测用例 #23：未确认封顶核减前，景区端看不到、也不通知
        assertThat(data(get("/api/v1/settle/statements", manager))).isEmpty();
        assertCode(get("/api/v1/settle/statements/" + statement, manager), ErrorCode.FORBIDDEN);
        assertThat(notifyLogs("settle_pending")).isEmpty();

        JsonNode data = data(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-25.00", "adjustments", List.of(), "requestId", "cap-1"), fin));

        assertThat(data.get("status").asInt()).isEqualTo(1);
        assertThat(data.get("statusName").asText()).isEqualTo("待确认");
        assertMoney(data.get("capDeduction").asText(), "-25.00");
        assertMoney(data.get("payableAmount").asText(), "50.00");
        assertMoney(data.get("countAmount").asText(), "75.00");
        assertMoney(data.get("unitPrice").asText(), "25.00");
        assertThat(data.get("merchantName").asText()).isEqualTo(M_NIANGZIGUAN_NAME);
        assertThat(data.get("confirmDeadline").asText())
                .isEqualTo(lastMonth().plusMonths(1).atDay(10).toString());

        Map<String, Object> row = statementRow(statement);
        assertThat(row.get("status")).isEqualTo(1);
        List<Map<String, Object>> items = itemsOf(statement);
        List<Map<String, Object>> capRows = items.stream().filter(r -> ((Number) r.get("item_type")).intValue() == 3).toList();
        assertThat(capRows).hasSize(1);
        assertThat(((Number) capRows.get(0).get("card_id")).longValue()).isEqualTo(overCap);
        assertMoney(capRows.get(0).get("amount"), "-25.00");
        assertThat(capRows.get(0).get("remark")).isEqualTo("单卡累计超封顶");
        assertThat(capRows.get(0).get("version")).isEqualTo(1);
        assertThat(items.stream().filter(r -> ((Number) r.get("item_type")).intValue() == 1).count()).isEqualTo(3);

        // 审计：财务（后台用户）操作
        List<Map<String, Object>> audits = auditLogs("cap_confirm");
        assertThat(audits).hasSize(1);
        assertThat(((Number) audits.get(0).get("operator_type")).intValue()).isEqualTo(1);
        assertThat(((Number) audits.get(0).get("operator_id")).longValue()).isPositive();
        assertThat(audits.get(0).get("target_id")).isEqualTo(String.valueOf(statement));
        assertThat(audits.get(0).get("summary").toString()).contains("财务确认封顶核减 -25.00");

        // 通知景区管理员（短信 mock 写 t_notify_log），文案含月份、应结金额、截止日
        List<Map<String, Object>> notes = notifyLogs("settle_pending");
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0).get("biz_type")).isEqualTo("statement");
        assertThat(notes.get(0).get("biz_id")).isEqualTo(String.valueOf(statement));
        assertThat(notes.get(0).get("content").toString())
                .contains(M_NIANGZIGUAN_NAME)
                .contains(month)
                .contains("应结 50.00 元")
                .contains("/settle/" + statement);

        // 景区端现在能看到（待确认）
        JsonNode list = data(get("/api/v1/settle/statements", manager));
        assertThat(list).hasSize(1);
        assertThat(id(list.get(0))).isEqualTo(statement);
        assertThat(list.get(0).get("status").asInt()).isEqualTo(1);

        // 重复确认：7002
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-25.00", "requestId", "cap-2"), fin), ErrorCode.STATE_NOT_ALLOWED);
    }

    @Test
    void confirmCapValidatesAmountsAndRole() throws Exception {
        String month = lastMonthStr();
        long overCap = seedOverCapCard();
        long statement = generateFor(M_NIANGZIGUAN, month);
        String fin = adminLogin("fin01");

        // 角色与幂等键
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-25.00", "requestId", "x"), adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap", Map.of("capDeduction", "-25.00"), fin),
                ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap", Map.of("requestId", "x"), fin),
                ErrorCode.PARAM);
        // 格式 / 范围：7003（正数、超出按次金额、与分卡核减不一致）
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "25.00", "requestId", "x"), fin), ErrorCode.CAP_AMOUNT_INVALID);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-26.00", "requestId", "x"), fin), ErrorCode.CAP_AMOUNT_INVALID);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-10.00", "requestId", "x"), fin), ErrorCode.CAP_AMOUNT_INVALID);
        // 分卡调整：超过建议额 7003；缺原因 / 不在清单中的卡 1001
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-30.00", "requestId", "x", "adjustments",
                        List.of(Map.of("cardId", overCap, "amount", "-30.00", "reason", "r"))), fin),
                ErrorCode.CAP_AMOUNT_INVALID);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-10.00", "requestId", "x", "adjustments",
                        List.of(Map.of("cardId", overCap, "amount", "-10.00"))), fin), ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-10.00", "requestId", "x", "adjustments",
                        List.of(Map.of("cardId", 123456L, "amount", "-10.00", "reason", "r"))), fin), ErrorCode.PARAM);
        // 任一校验失败都不改状态、不写审计
        assertThat(statementRow(statement).get("status")).isEqualTo(0);
        assertThat(auditLogs("cap_confirm")).isEmpty();
        assertThat(notifyLogs("settle_pending")).isEmpty();
    }

    /** 分卡调整：调整值替换建议额，合计随之变化，调整原因写进封顶核减行。 */
    @Test
    void confirmCapAppliesPerCardAdjustment() throws Exception {
        String month = lastMonthStr();
        long cardX = seedOverCapCard();
        // 另一张卡：藏山 25（3 日）、娘子关 25（10 日，计费 8.30）、娘子关 25（20 日）→ 娘子关建议核减 41.70
        long cardZ = seedCard();
        seedVerifyRecord(cardZ, M_CANGSHAN, lastMonthDay(3, 9), "25.00");
        seedVerifyRecord(cardZ, M_NIANGZIGUAN, lastMonthDay(10, 9), "25.00");
        seedVerifyRecord(cardZ, M_NIANGZIGUAN, lastMonthDay(20, 9), "25.00");
        long statement = generateFor(M_NIANGZIGUAN, month);
        assertMoney(statementField(statement, "cap_deduction", BigDecimal.class), "-66.70");

        JsonNode data = data(post("/api/v1/admin/settle/statements/" + statement + "/cap", Map.of(
                "capDeduction", "-51.70",
                "adjustments", List.of(Map.of("cardId", cardX, "amount", "-10.00", "reason", "现场核实，部分核减")),
                "requestId", "cap-adj"), adminLogin("fin01")));

        assertThat(data.get("status").asInt()).isEqualTo(1);
        assertMoney(data.get("capDeduction").asText(), "-51.70");
        assertMoney(data.get("payableAmount").asText(), "48.30");
        List<Map<String, Object>> capRows = itemsOf(statement).stream()
                .filter(r -> ((Number) r.get("item_type")).intValue() == 3).toList();
        assertThat(capRows).hasSize(2);
        Map<String, Object> rowX = capRows.stream().filter(r -> ((Number) r.get("card_id")).longValue() == cardX)
                .findFirst().orElseThrow();
        assertMoney(rowX.get("amount"), "-10.00");
        assertThat(rowX.get("remark")).isEqualTo("现场核实，部分核减");
        Map<String, Object> rowZ = capRows.stream().filter(r -> ((Number) r.get("card_id")).longValue() == cardZ)
                .findFirst().orElseThrow();
        assertMoney(rowZ.get("amount"), "-41.70");
        assertThat(rowZ.get("remark")).isEqualTo("单卡累计超封顶");
        // 核销明细不受影响
        assertThat(itemsOf(statement).stream().filter(r -> ((Number) r.get("item_type")).intValue() == 1).count())
                .isEqualTo(4);
    }

    /** 必测用例 #25：异议复核 → 重出单（version +1、红字冲减行、截止日 = 重出日 + 5 天）→ 景区可再确认。 */
    @Test
    void regenerateReversesExcludedRecordsAndScenicCanConfirmAgain() throws Exception {
        String month = lastMonthStr();
        seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        long r2 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(6, 9), "25.00");
        seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(7, 9), "25.00");
        long statement = generateFor(M_NIANGZIGUAN, month);
        String fin = adminLogin("fin01");
        String ops = adminLogin("ops01");
        String manager = managerToken(M_NIANGZIGUAN);
        data(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "0.00", "requestId", "cap"), fin));
        setDeadline(statement, Yq.today().plusDays(3));

        // 非有异议状态不能重出单（7002）；财务不能重出单（2002）
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/regenerate",
                Map.of("requestId", "r"), ops), ErrorCode.STATE_NOT_ALLOWED);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/regenerate",
                Map.of("requestId", "r"), fin), ErrorCode.FORBIDDEN);

        // 景区提异议 → 运营逐笔复核标不计费 → 重出单
        data(post("/api/v1/settle/statements/" + statement + "/objection",
                Map.of("recordIds", List.of(r2), "reason", "11-25 下午两笔系统显示核销，现场无对应游客", "requestId", "obj-1"),
                manager));
        markExclude(r2, true, "同设备短时多笔");
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/regenerate", Map.of(), ops), ErrorCode.PARAM);

        JsonNode v2 = data(post("/api/v1/admin/settle/statements/" + statement + "/regenerate",
                Map.of("requestId", "reg-1"), ops));

        assertThat(v2.get("version").asInt()).isEqualTo(2);
        assertThat(v2.get("status").asInt()).isEqualTo(1);
        assertThat(v2.get("statusName").asText()).isEqualTo("待确认");
        assertThat(v2.get("confirmDeadline").asText()).isEqualTo(Yq.today().plusDays(5).toString());
        assertThat(v2.get("reviewRounds").asInt()).isEqualTo(1);
        assertMoney(v2.get("adjustAmount").asText(), "-25.00");
        assertMoney(v2.get("payableAmount").asText(), "50.00");
        assertThat(v2.get("objectionReason").asText()).contains("现场无对应游客");
        assertThat(v2.get("objectionRecordIds")).hasSize(1);
        List<Map<String, Object>> redRows = itemsOf(statement).stream()
                .filter(r -> ((Number) r.get("item_type")).intValue() == 2).toList();
        assertThat(redRows).hasSize(1);
        assertThat(((Number) redRows.get(0).get("verify_record_id")).longValue()).isEqualTo(r2);
        assertMoney(redRows.get(0).get("amount"), "-25.00");
        assertThat(redRows.get(0).get("remark")).isEqualTo("同设备短时多笔");
        assertThat(redRows.get(0).get("version")).isEqualTo(2);
        // 核销明细行只追加不删除：仍在
        assertThat(itemsOf(statement).stream().filter(r -> ((Number) r.get("item_type")).intValue() == 1).count())
                .isEqualTo(3);
        List<Map<String, Object>> audits = auditLogs("regenerate");
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).get("summary").toString()).contains("红字冲减重出单 v2");
        assertThat(notifyLogs("settle_reissued")).hasSize(1);
        assertThat(notifyLogs("settle_reissued").get(0).get("content").toString()).contains("应结 50.00 元");

        // 景区再确认：截止日 = 重出日 + 5 天，可以确认
        JsonNode confirmed = data(post("/api/v1/settle/statements/" + statement + "/confirm",
                Map.of("requestId", "confirm-1"), manager));
        assertThat(confirmed.get("status").asInt()).isEqualTo(2);
        assertThat(confirmed.get("confirmType").asInt()).isEqualTo(1);
    }

    /** 同一结算单最多复核 2 轮（settle.max_review_rounds），之后仍有异议则挂起并备注「转线下协商」。 */
    @Test
    void regenerateCapsAtTwoRoundsAndSuspends() throws Exception {
        String month = lastMonthStr();
        long r1 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");
        long r2 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(6, 9), "25.00");
        long r3 = seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(7, 9), "25.00");
        long statement = generateFor(M_NIANGZIGUAN, month);
        String ops = adminLogin("ops01");
        String manager = managerToken(M_NIANGZIGUAN);
        data(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "0.00", "requestId", "cap"), adminLogin("fin01")));
        setDeadline(statement, Yq.today().plusDays(3));
        String objection = "/api/v1/settle/statements/" + statement + "/objection";
        String regenerate = "/api/v1/admin/settle/statements/" + statement + "/regenerate";

        // 第 1 轮
        data(post(objection, Map.of("recordIds", List.of(r2), "reason", "第一轮异议，请复核这笔", "requestId", "o1"), manager));
        markExclude(r2, true, "同设备短时多笔");
        JsonNode v2 = data(post(regenerate, Map.of("requestId", "g1"), ops));
        assertThat(v2.get("version").asInt()).isEqualTo(2);
        assertThat(v2.get("reviewRounds").asInt()).isEqualTo(1);
        // 第 2 轮
        data(post(objection, Map.of("recordIds", List.of(r3), "reason", "第二轮仍有疑问，再复核一次", "requestId", "o2"), manager));
        markExclude(r3, true, "游客未入园");
        JsonNode v3 = data(post(regenerate, Map.of("requestId", "g2"), ops));
        assertThat(v3.get("version").asInt()).isEqualTo(3);
        assertThat(v3.get("reviewRounds").asInt()).isEqualTo(2);
        assertMoney(v3.get("adjustAmount").asText(), "-50.00");
        assertMoney(v3.get("payableAmount").asText(), "25.00");
        // 第 3 次异议：不再重出，挂起
        data(post(objection, Map.of("recordIds", List.of(r1), "reason", "第三轮仍然有异议，请线下核对", "requestId", "o3"), manager));
        JsonNode suspended = data(post(regenerate, Map.of("requestId", "g3"), ops));

        assertThat(suspended.get("status").asInt()).isEqualTo(4);
        assertThat(suspended.get("statusName").asText()).isEqualTo("有异议");
        assertThat(suspended.get("version").asInt()).isEqualTo(3);
        assertThat(suspended.get("reviewRounds").asInt()).isEqualTo(2);
        assertThat(suspended.get("remark").asText()).isEqualTo("转线下协商");
        assertThat(auditLogs("regenerate")).hasSize(3);
        assertThat(auditLogs("regenerate").get(2).get("summary").toString()).contains("转线下协商");
        // 挂起的单不会被逾期默认确认（状态不是待确认）
        assertThat(statementField(statement, "status", Integer.class)).isEqualTo(4);
        assertThat(notifyLogs("settle_reissued")).hasSize(2);
    }

    /** #83 登记付款：已确认 → 已付款，核销记录 settle_status=1。 */
    @Test
    void payMarksStatementPaidAndRecordsSettled() throws Exception {
        String month = lastMonthStr();
        long statement = seedStatement(M_GUANSHAN, month, 2, "18.00");
        long card = seedCard();
        long r1 = seedVerifyRecord(card, M_GUANSHAN, lastMonthDay(5, 9), "18.00");
        long r2 = seedVerifyRecord(seedCard(), M_GUANSHAN, lastMonthDay(6, 9), "18.00");
        attachRecords(statement, r1, r2);
        String fin = adminLogin("fin01");
        String payTime = Yq.today().minusDays(1).atTime(10, 30).format(DATE_TIME);

        // 角色与校验
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/pay",
                Map.of("payTime", payTime), adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/pay", Map.of("voucherUrl", "/files/v.pdf"), fin),
                ErrorCode.PARAM);
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/pay",
                Map.of("payTime", Yq.today().plusDays(3).atTime(10, 0).format(DATE_TIME)), fin), ErrorCode.PARAM);

        JsonNode paid = data(post("/api/v1/admin/settle/statements/" + statement + "/pay",
                Map.of("payTime", payTime, "voucherUrl", "/files/voucher/pay.pdf", "requestId", "pay-1"), fin));

        assertThat(paid.get("status").asInt()).isEqualTo(3);
        assertThat(paid.get("statusName").asText()).isEqualTo("已付款");
        assertThat(paid.get("payVoucher").asText()).isEqualTo("/files/voucher/pay.pdf");
        assertThat(paid.get("payTime").asText()).isEqualTo(payTime);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_verify_record WHERE statement_id = ? AND settle_status = 1",
                Integer.class, statement)).isEqualTo(2);
        assertThat(auditLogs("pay")).hasSize(1);
        assertThat(auditLogs("pay").get(0).get("summary").toString()).contains("登记付款 36.00");

        // 已付款是终态：再登记 7002；未确认的单也不能登记
        assertCode(post("/api/v1/admin/settle/statements/" + statement + "/pay",
                Map.of("payTime", payTime, "requestId", "pay-2"), fin), ErrorCode.STATE_NOT_ALLOWED);
        long pending = seedStatement(M_CANGSHAN, month, 1, "25.00");
        assertCode(post("/api/v1/admin/settle/statements/" + pending + "/pay",
                Map.of("payTime", payTime, "requestId", "pay-3"), fin), ErrorCode.STATE_NOT_ALLOWED);
    }

    /** #84 导出：xlsx、文件名含导出时间、带「内部」水印、列见附录 D.5、不含敏感信息（必测用例 #21 / #40）。 */
    @Test
    void exportXlsxHasWatermarkColumnsAndNoSensitiveData() throws Exception {
        String month = lastMonthStr();
        seedOverCapCard();
        long operator = seedVerifyAccount("op", "李检票", M_NIANGZIGUAN, 1);
        seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(3, 14), "25.00", 1, operator);
        seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(4, 15), "25.00", 2, operator);
        long statement = generateFor(M_NIANGZIGUAN, month);
        data(post("/api/v1/admin/settle/statements/" + statement + "/cap",
                Map.of("capDeduction", "-25.00", "requestId", "cap"), adminLogin("fin01")));

        MvcResult result = getRaw("/api/v1/admin/settle/statements/" + statement + "/export", adminLogin("ops01"));
        byte[] bytes = result.getResponse().getContentAsByteArray();
        String disposition = result.getResponse().getHeader("Content-Disposition");
        assertThat(disposition).contains("attachment").contains("filename*=UTF-8''")
                .contains("%E7%BB%93%E7%AE%97%E6%98%8E%E7%BB%86_%E5%A8%98%E5%AD%90%E5%85%B3%E6%99%AF%E5%8C%BA_" + month + "_v1_")
                .endsWith(".xlsx");
        assertThat(result.getResponse().getContentType()).contains("spreadsheetml");

        List<Map<String, Object>> items = itemsOf(statement);
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = readXlsx(bytes)) {
            Sheet sheet = wb.getSheetAt(0);
            // 首行水印 + 表头 + 数据
            Row title = sheet.getRow(0);
            assertThat(title.getCell(0).getStringCellValue()).startsWith("内部").contains(month).contains("v1");
            Row header = sheet.getRow(1);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("明细类型");
            assertThat(header.getCell(1).getStringCellValue()).isEqualTo("核销时间");
            assertThat(header.getCell(2).getStringCellValue()).isEqualTo("卡号后 4 位");
            assertThat(header.getCell(3).getStringCellValue()).isEqualTo("持卡人");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("核销员");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("核销方式");
            assertThat(header.getCell(6).getStringCellValue()).isEqualTo("单价");
            assertThat(header.getCell(7).getStringCellValue()).isEqualTo("金额");
            assertThat(header.getCell(8).getStringCellValue()).isEqualTo("备注");
            assertThat(sheet.getLastRowNum()).isEqualTo(items.size() + 1);
            assertThat(sheet.getHeader().getCenter()).isEqualTo("内部");
            assertThat(sheet.getFooter().getCenter()).isEqualTo("内部");

            // 核销员 / 核销方式来自核销记录；封顶核减行金额为负、没有单价
            Row manual = rowOf(sheet, "手输卡号");
            assertThat(manual.getCell(4).getStringCellValue()).isEqualTo("李检票");
            assertThat(manual.getCell(6).getNumericCellValue()).isEqualTo(25.00);
            assertThat(manual.getCell(7).getNumericCellValue()).isEqualTo(25.00);
            assertThat(manual.getCell(1).getStringCellValue()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
            Row scan = rowOf(sheet, "扫码");
            assertThat(scan.getCell(2).getStringCellValue()).hasSize(4);
            assertThat(scan.getCell(3).getStringCellValue()).isEqualTo("张 *");
            Row capRow = rowOf(sheet, "封顶核减");
            assertThat(capRow.getCell(7).getNumericCellValue()).isEqualTo(-25.00);
            assertThat(capRow.getCell(6).getNumericCellValue()).isEqualTo(0.0);
            assertThat(capRow.getCell(8).getStringCellValue()).isEqualTo("单卡累计超封顶");
            assertThat(capRow.getCell(4).getStringCellValue()).isEmpty();

            // 必测用例 #40：导出文件里没有完整身份证号 / 手机号 / 明文姓名（持卡人列只有脱敏姓名）
            for (Row row : sheet) {
                for (Cell cell : row) {
                    String text = cell.getCellType() == CellType.STRING ? cell.getStringCellValue() : "";
                    assertThat(text).doesNotContain("140303199001011234").doesNotContain("13812345678")
                            .doesNotContain("张三丰");
                }
            }
            for (int r = 2; r <= sheet.getLastRowNum(); r++) {
                Cell holder = sheet.getRow(r).getCell(3);
                if (holder != null && holder.getCellType() == CellType.STRING && !holder.getStringCellValue().isEmpty()) {
                    assertThat(holder.getStringCellValue()).endsWith("*");
                }
            }
        }
    }

    @Test
    void exportRejectsWrongAudienceAndUnknownStatement() throws Exception {
        long statement = seedStatement(M_NIANGZIGUAN, lastMonthStr(), 1, "25.00");
        assertCode(get("/api/v1/admin/settle/statements/" + statement + "/export", managerToken(M_NIANGZIGUAN)),
                ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/admin/settle/statements/999999/export", adminLogin("fin01")), ErrorCode.PARAM);
    }

    private static Row rowOf(Sheet sheet, String typeOrMethod) {
        for (Row row : sheet) {
            if (row.getRowNum() < 2) {
                continue;
            }
            if (typeOrMethod.equals(cellText(row.getCell(0))) || typeOrMethod.equals(cellText(row.getCell(5)))) {
                return row;
            }
        }
        throw new AssertionError("导出里找不到行：" + typeOrMethod);
    }

    private static String cellText(Cell cell) {
        return cell == null || cell.getCellType() != CellType.STRING ? "" : cell.getStringCellValue();
    }
}
