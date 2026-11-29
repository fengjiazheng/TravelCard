package cn.yqcard.channel.excel;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link ExcelSupport} 纯单元测试（不起 Spring 上下文）。 */
class ExcelSupportTest {

    @Test
    void writeAndReadBackWithInternalMark() throws Exception {
        Workbook wb = ExcelSupport.newWorkbook("对账单", true);
        Sheet sheet = wb.getSheetAt(0);
        assertThat(ExcelSupport.headerRow(sheet)).isEqualTo(1);
        int row = ExcelSupport.writeHeader(sheet, 1, List.of("卡号后 4 位", "持卡人", "次数"));
        row = ExcelSupport.writeRow(sheet, row, List.of("1234", "张三丰", 3));
        row = ExcelSupport.writeRow(sheet, row, java.util.Arrays.asList("5678", null, LocalDate.of(2027, 3, 31)));
        ExcelSupport.writeRow(sheet, row, List.of("9012", "李四", LocalDateTime.of(2026, 11, 27, 8, 30, 0)));

        byte[] bytes = ExcelSupport.toBytes(wb);
        assertThat(bytes.length).isGreaterThan(4);
        // xlsx 是 zip 容器，文件头 PK
        assertThat(new String(bytes, 0, 2, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("PK");

        try (Workbook read = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            Sheet s = read.getSheetAt(0);
            assertThat(read.getSheetName(0)).isEqualTo("对账单");
            Row title = s.getRow(0);
            assertThat(title.getCell(0).getStringCellValue()).contains("内部");
            Row header = s.getRow(1);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("卡号后 4 位");
            assertThat(header.getCell(2).getStringCellValue()).isEqualTo("次数");
            Row r2 = s.getRow(2);
            assertThat(r2.getCell(0).getStringCellValue()).isEqualTo("1234");
            assertThat(r2.getCell(1).getStringCellValue()).isEqualTo("张三丰");
            assertThat(r2.getCell(2).getNumericCellValue()).isEqualTo(3.0);
            Row r3 = s.getRow(3);
            assertThat(r3.getCell(0).getStringCellValue()).isEqualTo("5678");
            assertThat(r3.getCell(1).getCellType() == org.apache.poi.ss.usermodel.CellType.BLANK
                    || r3.getCell(1).getStringCellValue().isEmpty()).isTrue();
            assertThat(r3.getCell(2).getStringCellValue()).isEqualTo("2027-03-31");
            Row r4 = s.getRow(4);
            assertThat(r4.getCell(2).getStringCellValue()).isEqualTo("2026-11-27 08:30:00");
        }
    }

    @Test
    void workbookWithoutInternalMarkStartsHeaderAtRow0() throws Exception {
        Workbook wb = ExcelSupport.newWorkbook("名单", false);
        Sheet sheet = wb.getSheetAt(0);
        assertThat(ExcelSupport.headerRow(sheet)).isZero();
        ExcelSupport.writeHeader(sheet, 0, List.of("姓名", "手机号", "身份证号"));
        ExcelSupport.writeRow(sheet, 1, List.of("王五", "13800001111", "140302199001010011"));
        byte[] bytes = ExcelSupport.toBytes(wb);
        try (Workbook read = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            Sheet s = read.getSheetAt(0);
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).isEqualTo("姓名");
            assertThat(s.getRow(1).getCell(2).getStringCellValue()).isEqualTo("140302199001010011");
        }
    }

    @Test
    void timestampIsYyyyMmDdHhMmSs() {
        // yyyyMMddHHmmss（Asia/Shanghai），文件名用
        assertThat(ExcelSupport.timestamp()).matches("^\\d{14}$");
    }
}
