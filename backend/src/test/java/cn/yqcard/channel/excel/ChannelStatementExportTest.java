package cn.yqcard.channel.excel;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 工会进度对账单导出（#49，附录 D.4）；必测 #40 / #21：无完整身份证号、手机号、姓名，文件带「内部」水印。 */
class ChannelStatementExportTest extends ChannelTestBase {

    private static final String EXPORT = "/api/v1/channel/orders/%d/statement/export";

    private long channelA;
    private long channelB;
    private String tokenA;
    private String tokenB;
    private long orderId;
    private String idCard;
    private String mobile;

    @BeforeEach
    void setUp() {
        channelA = insertChannel("阳泉市总工会", "李红", "12800010001", 1);
        channelB = insertChannel("矿区总工会", "王强", "12800010002", 1);
        tokenA = channelToken(channelA);
        tokenB = channelToken(channelB);
        orderId = insertChannelOrder(channelA, 1, 10, ChannelStatus.DELIVER_ROSTER, ChannelStatus.SOURCE_H5,
                ChannelStatus.ORDER_EXECUTING);
        idCard = validIdCard("14030419900101001");
        mobile = "13800030001";
    }

    @Test
    void exportContainsOnlyTailAndMaskedNames() throws Exception {
        long zhang = insertHolder("张三丰", idCard, mobile);
        long ouyang = insertHolder("欧阳锋", validIdCard("14030419900101002"), "13800030002");
        long active = insertCard(orderId, zhang, 3, ChannelStatus.CARD_ACTIVE, 5);
        long pending = insertCard(orderId, null, 2, ChannelStatus.CARD_PENDING_REALNAME, 0);
        long voided = insertCard(orderId, ouyang, 3, ChannelStatus.CARD_VOID, 0);
        jdbc.update("UPDATE t_card SET activate_time = ? WHERE id = ?", java.sql.Timestamp.valueOf("2026-11-20 10:00:00"),
                active);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", java.sql.Date.valueOf("2027-11-19"), active);

        MockHttpServletResponse response = download(String.format(EXPORT, orderId), tokenA);
        assertThat(response.getContentType()).startsWith(ExcelSupport.XLSX_CONTENT_TYPE);
        String disposition = response.getHeader("Content-Disposition");
        assertThat(disposition).startsWith("attachment;").contains("filename*=UTF-8''%E5%AF%B9%E8%B4%A6%E5%8D%95_")
                .endsWith(".xlsx");
        String orderNo = jdbc.queryForObject("SELECT order_no FROM t_channel_order WHERE id = ?", String.class, orderId);
        assertThat(disposition).contains(java.net.URLEncoder.encode("对账单_" + orderNo + "_", StandardCharsets.UTF_8));

        byte[] bytes = response.getContentAsByteArray();
        DataFormatter formatter = new DataFormatter();
        List<String> allCells = new ArrayList<>();
        try (InputStream in = new ByteArrayInputStream(bytes); Workbook wb = WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(wb.getSheetName(0)).isEqualTo("对账单");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).contains("内部");
            Row header = sheet.getRow(1);
            assertThat(header.getPhysicalNumberOfCells()).isEqualTo(6);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("卡号后 4 位");
            assertThat(header.getCell(1).getStringCellValue()).isEqualTo("持卡人");
            assertThat(header.getCell(2).getStringCellValue()).isEqualTo("激活状态");
            assertThat(header.getCell(3).getStringCellValue()).isEqualTo("激活日期");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("有效期至");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("累计核销次数");
            assertThat(sheet.getLastRowNum()).isEqualTo(4);

            String activeNo = jdbc.queryForObject("SELECT card_no FROM t_card WHERE id = ?", String.class, active);
            Row r1 = sheet.getRow(2);
            assertThat(r1.getCell(0).getStringCellValue()).isEqualTo(activeNo.substring(activeNo.length() - 4));
            assertThat(r1.getCell(1).getStringCellValue()).isEqualTo("张 *");
            assertThat(r1.getCell(2).getStringCellValue()).isEqualTo("已激活");
            assertThat(r1.getCell(3).getStringCellValue()).isEqualTo("2026-11-20");
            assertThat(r1.getCell(4).getStringCellValue()).isEqualTo("2027-11-19");
            assertThat(r1.getCell(5).getNumericCellValue()).isEqualTo(5.0);

            Row r2 = sheet.getRow(3);
            assertThat(r2.getCell(1).getStringCellValue()).isEmpty();
            assertThat(r2.getCell(2).getStringCellValue()).isEqualTo("未激活");
            assertThat(formatter.formatCellValue(r2.getCell(3))).isEmpty();
            assertThat(r2.getCell(4).getStringCellValue()).isEqualTo(today().plusDays(364).toString());
            assertThat(r2.getCell(5).getNumericCellValue()).isZero();

            Row r3 = sheet.getRow(4);
            assertThat(r3.getCell(1).getStringCellValue()).isEqualTo("欧阳 *");
            assertThat(r3.getCell(2).getStringCellValue()).isEqualTo("已作废");
            assertThat(formatter.formatCellValue(r3.getCell(3))).isEqualTo(today().toString());

            for (Row row : sheet) {
                for (Cell cell : row) {
                    allCells.add(formatter.formatCellValue(cell));
                }
            }
        }
        // 必测 #40：整个工作簿里没有任何单元格等于完整身份证号、手机号或姓名
        assertThat(allCells).doesNotContain(idCard).doesNotContain(mobile)
                .doesNotContain("张三丰").doesNotContain("欧阳锋");
        String joined = String.join("|", allCells);
        assertThat(joined).doesNotContain("1403041990").doesNotContain("1380003").doesNotContain("张三丰")
                .doesNotContain("欧阳锋");
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'channel_statement_export' AND target_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
        // 不落盘
        try (var files = Files.list(Path.of(yqProperties.getUpload().getDir()))) {
            assertThat(files.filter(p -> p.getFileName().toString().endsWith(".xlsx")).count()).isZero();
        }
        assertThat(pending).isPositive();
        assertThat(voided).isPositive();
    }

    @Test
    void exportRequiresOwnPaidOrder() throws Exception {
        assertCode(objectMapper.readTree(download(String.format(EXPORT, orderId), tokenB)
                .getContentAsString(StandardCharsets.UTF_8)), ErrorCode.FORBIDDEN);
        long unpaid = insertChannelOrder(channelA, 1, 10, ChannelStatus.DELIVER_ROSTER, ChannelStatus.SOURCE_H5,
                ChannelStatus.ORDER_PENDING_PAY);
        assertCode(objectMapper.readTree(download(String.format(EXPORT, unpaid), tokenA)
                .getContentAsString(StandardCharsets.UTF_8)), ErrorCode.PARAM);
        assertCode(objectMapper.readTree(download(String.format(EXPORT, 999999), tokenA)
                .getContentAsString(StandardCharsets.UTF_8)), ErrorCode.PARAM);
        assertThat(download(String.format(EXPORT, orderId), null).getContentAsString(StandardCharsets.UTF_8))
                .contains("2001");
        assertThat(download(String.format(EXPORT, orderId), userToken("stmt")).getContentAsString(StandardCharsets.UTF_8))
                .contains("2001");
        assertThat(download(String.format(EXPORT, orderId), operatorToken()).getContentAsString(StandardCharsets.UTF_8))
                .contains("2001");
    }

    @Test
    void finishedOrderCanStillExport() throws Exception {
        long finished = insertChannelOrder(channelA, 1, 10, ChannelStatus.DELIVER_ROSTER, ChannelStatus.SOURCE_H5,
                ChannelStatus.ORDER_FINISHED);
        MockHttpServletResponse response = download(String.format(EXPORT, finished), tokenA);
        assertThat(response.getContentType()).startsWith(ExcelSupport.XLSX_CONTENT_TYPE);
        try (InputStream in = new ByteArrayInputStream(response.getContentAsByteArray());
             Workbook wb = WorkbookFactory.create(in)) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo(1);
        }
    }
}
