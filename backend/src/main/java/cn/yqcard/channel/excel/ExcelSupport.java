package cn.yqcard.channel.excel;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 通用 xlsx 写出工具（纯 POI，静态方法，不起 Spring 依赖）。
 *
 * <p>用法：{@code newWorkbook(sheet, true)} → {@link #writeHeader} → {@link #writeRow}… → {@link #toBytes} /
 * {@link #download}。{@code internalMark=true} 时第 0 行写一条合并居中的「内部资料 · 仅限内部使用」标题
 * （文档 7.1：导出文件内容带「内部」水印），表头写在下一行。
 * 日期 / 日期时间按 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss 写成文本单元格，读出来不会因格式丢位。
 */
public final class ExcelSupport {
    public static final String INTERNAL_MARK = "内部资料 · 仅限内部使用";
    public static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 标题行先按 8 列合并，writeHeader 时按表头实际列数重设。 */
    private static final int TITLE_MERGE_DEFAULT_COLS = 8;
    private static final int MIN_COL_WIDTH = 8;
    private static final int MAX_COL_WIDTH = 60;

    private ExcelSupport() {
    }

    /** 新建工作簿与第一个 sheet；internalMark=true 时第 0 行为「内部资料」标题。 */
    public static Workbook newWorkbook(String sheetName, boolean internalMark) {
        XSSFWorkbook workbook = new XSSFWorkbook();
        Sheet sheet = workbook.createSheet(sheetName);
        if (internalMark) {
            Row title = sheet.createRow(0);
            Cell cell = title.createCell(0);
            cell.setCellValue(INTERNAL_MARK);
            CellStyle style = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            font.setFontHeightInPoints((short) 12);
            style.setFont(font);
            style.setAlignment(HorizontalAlignment.CENTER);
            cell.setCellStyle(style);
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, TITLE_MERGE_DEFAULT_COLS - 1));
        }
        return workbook;
    }

    /** 表头应写在第几行（有「内部资料」标题行就是 1，否则 0）。 */
    public static int headerRow(Sheet sheet) {
        Row first = sheet.getRow(0);
        return first == null ? 0 : 1;
    }

    /** 写表头（加粗、居中、浅灰底）；返回下一行行号。 */
    public static int writeHeader(Sheet sheet, int rowIdx, List<String> headers) {
        Workbook workbook = sheet.getWorkbook();
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        Row row = sheet.createRow(rowIdx);
        for (int i = 0; i < headers.size(); i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(headers.get(i) == null ? "" : headers.get(i));
            cell.setCellStyle(style);
        }
        refitTitleMerge(sheet, headers.size());
        return rowIdx + 1;
    }

    /**
     * 写一行数据；单元格值支持 String / Number / LocalDate / LocalDateTime / Boolean / null（留空）。返回下一行行号。
     */
    public static int writeRow(Sheet sheet, int rowIdx, List<Object> cells) {
        Row row = sheet.getRow(rowIdx);
        if (row == null) {
            row = sheet.createRow(rowIdx);
        }
        for (int i = 0; i < cells.size(); i++) {
            Object value = cells.get(i);
            Cell cell = row.getCell(i);
            if (cell == null) {
                cell = row.createCell(i);
            }
            if (value == null) {
                cell.setBlank();
            } else if (value instanceof Number n) {
                cell.setCellValue(n.doubleValue());
            } else if (value instanceof LocalDate d) {
                cell.setCellValue(d.format(DATE));
            } else if (value instanceof LocalDateTime t) {
                cell.setCellValue(t.format(DATE_TIME));
            } else if (value instanceof Boolean b) {
                cell.setCellValue(b);
            } else {
                cell.setCellValue(value.toString());
            }
        }
        return rowIdx + 1;
    }

    /** 列宽自适应（按内容显示宽度粗估）后序列化为字节，并关闭工作簿。 */
    public static byte[] toBytes(Workbook workbook) {
        try (Workbook wb = workbook; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                autoFitColumns(wb.getSheetAt(i));
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("写出 xlsx 失败", e);
        }
    }

    /** 写成文件流响应：xlsx MIME + ASCII 兜底文件名 + RFC 5987 的 filename*。 */
    public static void download(HttpServletResponse response, String filename, byte[] content) {
        response.setContentType(XLSX_CONTENT_TYPE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"download.xlsx\"; filename*=UTF-8''" + encoded);
        response.setContentLength(content.length);
        try {
            response.getOutputStream().write(content);
        } catch (IOException e) {
            throw new UncheckedIOException("写出下载响应失败", e);
        }
    }

    /** 导出时间戳 yyyyMMddHHmmss（Asia/Shanghai，文件名用）。 */
    public static String timestamp() {
        return cn.yqcard.common.Yq.now().format(STAMP);
    }

    /** 标题行的合并范围改为与表头等宽。 */
    private static void refitTitleMerge(Sheet sheet, int cols) {
        if (headerRow(sheet) != 1) {
            return;
        }
        for (int i = sheet.getNumMergedRegions() - 1; i >= 0; i--) {
            CellRangeAddress region = sheet.getMergedRegion(i);
            if (region.getFirstRow() == 0 && region.getFirstColumn() == 0) {
                sheet.removeMergedRegion(i);
            }
        }
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, Math.max(cols - 1, 0)));
    }

    private static void autoFitColumns(Sheet sheet) {
        int firstRow = headerRow(sheet);
        Row header = sheet.getRow(firstRow);
        if (header == null) {
            return;
        }
        DataFormatter formatter = new DataFormatter();
        short lastCol = header.getLastCellNum();
        for (int c = 0; c < lastCol; c++) {
            int max = 0;
            for (int r = firstRow; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Cell cell = row.getCell(c);
                if (cell == null) {
                    continue;
                }
                max = Math.max(max, displayWidth(formatter.formatCellValue(cell)));
            }
            int width = Math.min(Math.max(max + 2, MIN_COL_WIDTH), MAX_COL_WIDTH);
            sheet.setColumnWidth(c, width * 256);
        }
    }

    /** 显示宽度：CJK 与全角按 2 列算。 */
    private static int displayWidth(String text) {
        if (text == null) {
            return 0;
        }
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            width += (ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0xFF00 && ch <= 0xFFEF) || ch == 0x3000 || ch == 0x00B7
                    ? 2 : 1;
        }
        return width;
    }
}
