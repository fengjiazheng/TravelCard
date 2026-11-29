package cn.yqcard.channel.roster;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工会端名单导入（#46）：逐行校验、错误文件、本单去重、卡模块拒绝、权限。
 * 导入是逐行 REQUIRES_NEW 提交的，团购单等造数必须先提交（{@link #inNewTransaction}）。
 */
class RosterImportTest extends ChannelTestBase {

    private static final String IMPORT = "/api/v1/channel/import";

    private long channelA;
    private long channelB;
    private String tokenA;
    private String tokenB;
    private long orderId;

    @BeforeEach
    void setUp() throws Exception {
        // 导入逐行 REQUIRES_NEW 提交，它要能看见单位与团购单：造数先提交
        channelA = inNewTransaction(() -> insertChannel("阳泉市总工会", "李红", "13000010001", 1));
        channelB = inNewTransaction(() -> insertChannel("矿区总工会", "王强", "13000010002", 1));
        tokenA = channelToken(channelA);
        tokenB = channelToken(channelB);
        orderId = inNewTransaction(() -> insertChannelOrder(channelA, 1, 100, ChannelStatus.DELIVER_ROSTER,
                ChannelStatus.SOURCE_H5, ChannelStatus.ORDER_EXECUTING));
    }

    // ---------- 造数 ----------

    /** 纯汉字姓名（姓名校验不允许数字），i 在 1~256 内各不相同。 */
    private static final String SURNAMES = "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨";

    private static String name(int i) {
        return "职工" + SURNAMES.charAt(i % 16) + SURNAMES.charAt((i / 16) % 16);
    }

    private static String mobile(int i) {
        return String.format("1390001%04d", i);
    }

    private static String idCard(int i) {
        return validIdCard(String.format("14030219900101%03d", i));
    }

    private static List<Object> validRow(int i) {
        return Arrays.asList(name(i), mobile(i), idCard(i));
    }

    private static byte[] roster(List<List<Object>> dataRows) {
        List<List<Object>> all = new ArrayList<>();
        all.add(Arrays.asList("姓名", "手机号", "身份证号"));
        all.addAll(dataRows);
        return xlsx(all);
    }

    private JsonNode upload(byte[] file, String token) throws Exception {
        return multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), token);
    }

    private int committedActivatedCount() throws Exception {
        return inNewTransaction(() -> ((Number) jdbc.queryForMap(
                "SELECT activated_count FROM t_channel_order WHERE id = ?", orderId).get("activated_count")).intValue());
    }

    // ---------- 用例 ----------

    @Test
    void allValidRowsAreOpenedInIndependentTransactions() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            rows.add(validRow(i));
        }
        JsonNode result = data(upload(roster(rows), tokenA));
        assertThat(result.get("total").asInt()).isEqualTo(10);
        assertThat(result.get("success").asInt()).isEqualTo(10);
        assertThat(result.get("failed").asInt()).isZero();
        assertThat(result.get("existing").asInt()).isZero();
        assertThat(result.get("errors").size()).isZero();
        assertNullOrAbsent(result, "errorFileUrl");

        assertThat(committedActivatedCount()).isEqualTo(10);
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ? AND status = 1"
                + " AND source_type = 3 AND start_date = ?", orderId, today()))).isEqualTo(10);
        assertThat(inNewTransaction(() -> count("SELECT COUNT(DISTINCT holder_id) FROM t_card WHERE channel_order_id = ?",
                orderId))).isEqualTo(10);
        if (cardSpiIsJdbcStub()) {
            // 调用记录只对 JDBC 替身有效
            assertThat(JdbcCardSpi.batchCalls()).hasSize(10);
            assertThat(JdbcCardSpi.batchCalls().get(0).channelOrderId()).isEqualTo(orderId);
            assertThat(JdbcCardSpi.batchCalls().get(0).productId()).isEqualTo(1L);
        }
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_import' AND target_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
        assertThat(result.toString()).doesNotContain(idCard(1)).doesNotContain(mobile(1)).doesNotContain(name(1));
    }

    @Test
    void errorsAreReportedMaskedWithDownloadableFileAndReuploadSkipsExisting() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 14; i++) {
            rows.add(validRow(i));
        }
        String badId = idCard(15);
        badId = badId.substring(0, 17) + ("X".equals(badId.substring(17)) ? "0" : "X");
        rows.add(Arrays.asList("张", mobile(16), idCard(16)));                 // 姓名非 2~20 字
        rows.add(Arrays.asList(name(17), "1390001017", idCard(17)));          // 手机号 10 位
        rows.add(Arrays.asList(name(15), mobile(15), badId));                 // 校验位错
        rows.add(Arrays.asList(name(18), mobile(18), idCard(18)));
        rows.add(Arrays.asList(name(18), mobile(18), idCard(18)));            // 文件内重复
        rows.add(Arrays.asList(name(19), mobile(19), 140302199001010019L));   // 身份证填成数值
        rows.add(Arrays.asList(name(20), "", idCard(20)));                    // 手机号为空

        JsonNode result = data(upload(roster(rows), tokenA));
        // 必测 #17 缩小版：21 行含 6 条错误 → 15 成功、6 失败、错误行可下载
        assertThat(result.get("total").asInt()).isEqualTo(21);
        assertThat(result.get("success").asInt()).isEqualTo(15);
        assertThat(result.get("failed").asInt()).isEqualTo(6);
        assertThat(result.get("existing").asInt()).isZero();
        JsonNode errors = result.get("errors");
        assertThat(errors.size()).isEqualTo(6);

        Map<Integer, JsonNode> byRow = new HashMap<>();
        for (JsonNode e : errors) {
            byRow.put(e.get("row").asInt(), e);
        }
        assertThat(byRow.get(16).get("reason").asText()).isEqualTo("姓名为空或长度不符");
        assertThat(byRow.get(16).get("value").asText()).isEqualTo("张 *");
        assertThat(byRow.get(17).get("reason").asText()).isEqualTo("手机号格式错误");
        assertThat(byRow.get(17).get("value").asText()).isEqualTo("139 **** 1017");
        assertThat(byRow.get(18).get("reason").asText()).isEqualTo("身份证号格式或校验位错误");
        assertThat(byRow.get(18).get("value").asText()).isEqualTo("1403 ********** " + badId.substring(14));
        assertThat(byRow.get(20).get("reason").asText()).isEqualTo("文件内重复");
        assertThat(byRow.get(20).get("value").asText()).isEqualTo(cn.yqcard.common.Yq.Masks.name(name(18)));
        assertThat(byRow.get(21).get("reason").asText()).isEqualTo("身份证号须以文本格式填写");
        assertThat(byRow.get(21).get("value").asText()).startsWith("1403 ****");
        assertThat(byRow.get(22).get("reason").asText()).isEqualTo("手机号格式错误");
        assertThat(byRow.get(22).get("value").asText()).isEqualTo("****");
        for (JsonNode e : errors) {
            assertThat(e.toString()).doesNotContain(mobile(17)).doesNotContain(idCard(16)).doesNotContain(name(16));
        }
        assertThat(result.toString()).doesNotContain("1390001").doesNotContain("1403021990").doesNotContain("职工甲");

        // 错误文件：原模板三列 + 失败原因，数据行是失败行原文
        String errorFileUrl = result.get("errorFileUrl").asText();
        assertThat(errorFileUrl).startsWith("/files/roster-errors/err_").endsWith(".xlsx");
        Path file = Paths.get(yqProperties.getUpload().getDir(), "roster-errors",
                errorFileUrl.substring(errorFileUrl.lastIndexOf('/') + 1));
        assertThat(Files.exists(file)).isTrue();
        try (InputStream in = Files.newInputStream(file); Workbook wb = WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheetAt(0);
            Row header = sheet.getRow(0);
            assertThat(header.getPhysicalNumberOfCells()).isEqualTo(4);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("姓名");
            assertThat(header.getCell(3).getStringCellValue()).isEqualTo("失败原因");
            assertThat(sheet.getLastRowNum()).isEqualTo(6);
            Row first = sheet.getRow(1);
            assertThat(first.getCell(0).getStringCellValue()).isEqualTo("张");
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo(mobile(16));
            assertThat(first.getCell(3).getStringCellValue()).isEqualTo("姓名为空或长度不符");
            assertThat(sheet.getRow(6).getCell(3).getStringCellValue()).isEqualTo("手机号格式错误");
        }
        assertThat(committedActivatedCount()).isEqualTo(15);

        // 修正后重传全部 20 人：15 条已存在跳过、5 条成功，不重复开卡（必测 #17）
        List<List<Object>> fixed = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            fixed.add(validRow(i));
        }
        JsonNode reupload = data(upload(roster(fixed), tokenA));
        assertThat(reupload.get("success").asInt()).isEqualTo(5);
        assertThat(reupload.get("existing").asInt()).isEqualTo(15);
        assertThat(reupload.get("failed").asInt()).isZero();
        assertNullOrAbsent(reupload, "errorFileUrl");
        assertThat(committedActivatedCount()).isEqualTo(20);
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ?", orderId)))
                .isEqualTo(20);
    }

    @Test
    void cardModuleLimitIsReportedPerRow() throws Exception {
        String id = idCard(31);
        inNewTransaction(() -> {
            long holder = insertHolder(name(31), id, mobile(31));
            insertCard(0L, holder, 3, ChannelStatus.CARD_ACTIVE, 0);
            insertCard(0L, holder, 3, ChannelStatus.CARD_ACTIVE, 0);
            return null;
        });
        List<List<Object>> rows = List.of(validRow(32), Arrays.asList(name(31), mobile(31), id), validRow(33));
        JsonNode result = data(upload(roster(rows), tokenA));
        assertThat(result.get("total").asInt()).isEqualTo(3);
        assertThat(result.get("success").asInt()).isEqualTo(2);
        assertThat(result.get("failed").asInt()).isEqualTo(1);
        JsonNode error = result.get("errors").get(0);
        assertThat(error.get("row").asInt()).isEqualTo(3);
        assertThat(error.get("reason").asText()).isEqualTo("该身份证已持有 2 张卡");
        assertThat(error.get("value").asText()).isEqualTo("1403 ********** " + id.substring(14));
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card_holder WHERE id_card_hash = ?",
                crypto.sha256Hex(id)))).isEqualTo(1);
    }

    @Test
    void idCardsAlreadyOpenedForThisOrderAreSkippedAsExisting() throws Exception {
        String id = idCard(41);
        inNewTransaction(() -> {
            long holder = insertHolder(name(41), id, mobile(41));
            insertCard(orderId, holder, 3, ChannelStatus.CARD_ACTIVE, 0);
            return null;
        });
        List<List<Object>> rows = List.of(Arrays.asList(name(41), mobile(41), id), validRow(42), validRow(43));
        JsonNode result = data(upload(roster(rows), tokenA));
        assertThat(result.get("existing").asInt()).isEqualTo(1);
        assertThat(result.get("success").asInt()).isEqualTo(2);
        assertThat(result.get("failed").asInt()).isZero();
        assertThat(result.get("errors").size()).isZero();
        if (cardSpiIsJdbcStub()) {
            assertThat(JdbcCardSpi.batchCalls()).hasSize(2);
        }
        assertThat(committedActivatedCount()).isEqualTo(2);
    }

    @Test
    void rejectsUnpaidCodeModeOtherUnitAndBadFiles() throws Exception {
        byte[] file = roster(List.of(validRow(51)));

        long unpaid = insertChannelOrder(channelA, 1, 10, ChannelStatus.DELIVER_ROSTER, 1, ChannelStatus.ORDER_PENDING_PAY);
        JsonNode unpaidBody = multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(unpaid)), tokenA);
        assertCode(unpaidBody, ErrorCode.PARAM);
        assertThat(msg(unpaidBody)).contains("付款确认");

        long codeMode = insertChannelOrder(channelA, 1, 10, ChannelStatus.DELIVER_CODE, 1, ChannelStatus.ORDER_EXECUTING);
        JsonNode codeBody = multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(codeMode)), tokenA);
        assertCode(codeBody, ErrorCode.PARAM);
        assertThat(msg(codeBody)).contains("兑换码模式");

        assertCode(multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), tokenB),
                ErrorCode.FORBIDDEN);
        assertCode(multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", "999999"), tokenA), ErrorCode.PARAM);
        assertCode(multipart(IMPORT, file, "roster.xlsx", Map.of(), tokenA), ErrorCode.PARAM);
        assertCode(multipartWithoutFile(IMPORT, Map.of("orderId", String.valueOf(orderId)), tokenA), ErrorCode.PARAM);
        assertCode(multipart(IMPORT, new byte[0], "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), tokenA),
                ErrorCode.PARAM);
        JsonNode notExcel = multipart(IMPORT, "hello,world".getBytes(), "roster.csv",
                Map.of("orderId", String.valueOf(orderId)), tokenA);
        assertCode(notExcel, ErrorCode.PARAM);
        assertThat(msg(notExcel)).contains("文件格式不符");
        assertCode(multipart(IMPORT, "not a workbook".getBytes(), "roster.xlsx",
                Map.of("orderId", String.valueOf(orderId)), tokenA), ErrorCode.PARAM);
        assertCode(multipart(IMPORT, xlsx(List.of()), "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), tokenA),
                ErrorCode.PARAM);
        assertCode(multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), userToken("x")),
                ErrorCode.UNAUTHORIZED);
        assertCode(multipart(IMPORT, file, "roster.xlsx", Map.of("orderId", String.valueOf(orderId)), null),
                ErrorCode.UNAUTHORIZED);
        assertThat(committedActivatedCount()).isZero();
    }

    @Test
    void cardModuleFailuresAreReportedPerRowWithoutStoppingOthers() throws Exception {
        // 失败注入只对 JDBC 替身有效；合并后真实 CardSpi 下跳过
        assumeJdbcCardSpiStub();
        JdbcCardSpi.failNextBatch(BizException.param("模拟：开卡失败"));
        JsonNode first = data(upload(roster(List.of(validRow(61), validRow(62))), tokenA));
        assertThat(first.get("success").asInt()).isEqualTo(1);
        assertThat(first.get("failed").asInt()).isEqualTo(1);
        assertThat(first.get("errors").get(0).get("reason").asText()).isEqualTo("模拟：开卡失败");
        assertThat(committedActivatedCount()).isEqualTo(1);

        JdbcCardSpi.failNextBatch(new IllegalStateException("boom"));
        JsonNode second = data(upload(roster(List.of(validRow(63), validRow(64))), tokenA));
        assertThat(second.get("success").asInt()).isEqualTo(1);
        assertThat(second.get("failed").asInt()).isEqualTo(1);
        assertThat(second.get("errors").get(0).get("reason").asText()).isEqualTo("系统繁忙，开卡失败");
        assertThat(second.get("errors").get(0).get("value").asText()).isEqualTo(cn.yqcard.common.Yq.Masks.name(name(63)));
        assertThat(committedActivatedCount()).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'batch_open_failed' AND channel = 'alert'"))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = 'batch_open_failed'",
                String.class)).doesNotContain(name(63)).doesNotContain(idCard(63));
    }

    @Test
    void numericMobileCellsAreReadAsPlainDigits() throws Exception {
        List<List<Object>> rows = List.of(Arrays.asList(name(71), 13900010071L, idCard(71)));
        JsonNode result = data(upload(roster(rows), tokenA));
        assertThat(result.get("success").asInt()).isEqualTo(1);
        assertThat(inNewTransaction(() -> jdbc.queryForObject(
                "SELECT mobile_tail FROM t_card_holder WHERE id_card_hash = ?", String.class,
                crypto.sha256Hex(idCard(71))))).isEqualTo("0071");
    }
}
