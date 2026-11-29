package cn.yqcard.settle.service;

import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.JacksonAndAsyncConfig;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.vo.SettleItemVo;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 结算明细导出（文档附录 D.5，景区端 #34 与后台 #84 同一格式）：xlsx 文件流，文件名含导出时间，内容带「内部」水印。
 *
 * <p>只含卡号后 4 位与脱敏姓名，不含完整身份证号与手机号。水印实现：打印页眉 / 页脚居中「内部」，
 * 以及首行合并单元格的「内部资料」标识行。
 */
@Service
public class SettleExportService {

    public static final String WATERMARK = "内部";
    private static final String SHEET_NAME = "结算明细";
    private static final String[] HEADERS = {"明细类型", "核销时间", "卡号后 4 位", "持卡人", "核销员", "核销方式", "单价", "金额", "备注"};
    private static final int[] WIDTHS = {12, 20, 14, 12, 14, 12, 12, 14, 32};
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final SettleStatementService statements;

    public SettleExportService(SettleStatementService statements) {
        this.statements = statements;
    }

    /** 导出文件：文件名 + xlsx 内容。 */
    public record SettleExportFile(String fileName, byte[] content) {
    }

    /** 结算明细_{景区}_{月份}_v{版本}_{导出时间}.xlsx */
    public static String fileName(SettleStatementEntity st, LocalDateTime exportTime) {
        return "结算明细_" + st.getMerchantName() + "_" + st.getSettleMonth() + "_v" + st.getVersion() + "_"
                + exportTime.format(FILE_STAMP) + ".xlsx";
    }

    public SettleExportFile build(SettleStatementEntity st) {
        List<SettleItemVo> vos = statements.toItemVos(statements.itemsOfStatement(st.getId()));
        LocalDateTime exportTime = Yq.now();
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(SHEET_NAME);
            for (int i = 0; i < WIDTHS.length; i++) {
                sheet.setColumnWidth(i, WIDTHS[i] * 256);
            }
            CellStyle titleStyle = workbook.createCellStyle();
            Font titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 12);
            titleStyle.setFont(titleFont);
            titleStyle.setAlignment(HorizontalAlignment.CENTER);
            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            CellStyle moneyStyle = workbook.createCellStyle();
            DataFormat format = workbook.createDataFormat();
            moneyStyle.setDataFormat(format.getFormat("#,##0.00"));

            Row title = sheet.createRow(0);
            title.createCell(0).setCellValue(WATERMARK + "资料 · 结算明细 · " + st.getMerchantName() + " · "
                    + st.getSettleMonth() + " · v" + st.getVersion() + " · 导出时间 "
                    + exportTime.format(JacksonAndAsyncConfig.DATE_TIME));
            title.getCell(0).setCellStyle(titleStyle);
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, HEADERS.length - 1));

            Row header = sheet.createRow(1);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(headerStyle);
            }
            int rowNo = 2;
            for (SettleItemVo vo : vos) {
                Row row = sheet.createRow(rowNo++);
                text(row, 0, vo.itemName());
                text(row, 1, vo.verifyTime() == null ? "" : vo.verifyTime().format(JacksonAndAsyncConfig.DATE_TIME));
                text(row, 2, vo.cardNoTail() == null ? "" : vo.cardNoTail());
                text(row, 3, vo.holderMask() == null ? "" : vo.holderMask());
                text(row, 4, vo.operatorName() == null ? "" : vo.operatorName());
                text(row, 5, vo.verifyTypeName() == null ? "" : vo.verifyTypeName());
                money(row, 6, vo.unitPrice(), moneyStyle, false);
                money(row, 7, vo.amount(), moneyStyle, true);
                text(row, 8, vo.remark() == null ? "" : vo.remark());
            }
            sheet.createFreezePane(0, 2);
            sheet.getHeader().setCenter(WATERMARK);
            sheet.getFooter().setCenter(WATERMARK);
            workbook.write(out);
            return new SettleExportFile(fileName(st, exportTime), out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("生成结算明细文件失败", e);
        }
    }

    private static void text(Row row, int column, String value) {
        row.createCell(column).setCellValue(value);
    }

    /** 数值单元格；allowZero=false 时 0 留空（封顶核减行没有单价）。 */
    private static void money(Row row, int column, BigDecimal value, CellStyle style, boolean allowZero) {
        Cell cell = row.createCell(column);
        cell.setCellStyle(style);
        if (value != null && (allowZero || value.signum() != 0)) {
            cell.setCellValue(value.doubleValue());
        }
    }
}
