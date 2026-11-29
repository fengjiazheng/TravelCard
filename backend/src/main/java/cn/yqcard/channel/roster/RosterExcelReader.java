package cn.yqcard.channel.roster;

import cn.yqcard.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 名单 xlsx 解析（文档 5.3.1 / 附录 D.6）：首行表头，三列姓名 / 手机号 / 身份证号，一行一人。
 *
 * <p>只解析与做「格式层面」的判断；姓名 / 手机号 / 身份证的业务校验在 {@link RosterImportService}。
 * 姓名、手机号、身份证明文不进日志（日志只打行号）。
 */
@Slf4j
@Component
public class RosterExcelReader {
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_ROWS = 5000;
    static final String MSG_EMPTY = "文件为空或缺少表头";
    static final String MSG_TOO_LARGE = "文件不能超过 5MB";
    static final String MSG_BAD_FORMAT = "文件格式不符，请上传 xlsx 模板";
    static final String MSG_TOO_MANY_ROWS = "单次最多导入 5,000 行，请分批上传";
    static final String MSG_ID_CARD_NUMERIC = "身份证号须以文本格式填写";

    private static final List<String> EXCEL_EXTENSIONS = List.of("xlsx", "xls", "xlsm");

    /** 解析整个文件；格式不符 / 超限抛 1001。 */
    public List<RosterRow> read(byte[] bytes, String fileName) {
        if (bytes == null || bytes.length == 0) {
            throw BizException.param(MSG_EMPTY);
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw BizException.param(MSG_TOO_LARGE);
        }
        String ext = extension(fileName);
        if (!ext.isEmpty() && !EXCEL_EXTENSIONS.contains(ext)) {
            throw BizException.param(MSG_BAD_FORMAT);
        }
        Workbook workbook;
        try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
            workbook = WorkbookFactory.create(in);
        } catch (IOException | RuntimeException e) {
            log.info("名单文件无法解析：{}", e.getClass().getSimpleName());
            throw BizException.param(MSG_BAD_FORMAT);
        }
        try (workbook) {
            return readSheet(workbook.getSheetAt(0));
        } catch (IOException e) {
            throw new UncheckedIOException("关闭名单文件失败", e);
        }
    }

    private List<RosterRow> readSheet(Sheet sheet) {
        Row header = sheet.getRow(0);
        if (header == null || isRowBlank(header)) {
            throw BizException.param(MSG_EMPTY);
        }
        int[] columns = detectColumns(header);
        List<RosterRow> rows = new ArrayList<>();
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            String name = cellText(row.getCell(columns[0]));
            String mobile = cellText(row.getCell(columns[1]));
            Cell idCell = row.getCell(columns[2]);
            String idCard = cellText(idCell);
            if (name.isEmpty() && mobile.isEmpty() && idCard.isEmpty()) {
                continue;
            }
            if (rows.size() >= MAX_ROWS) {
                throw BizException.param(MSG_TOO_MANY_ROWS);
            }
            // 18 位身份证在 double 里会丢精度，不去猜，直接判该行失败
            String error = idCell != null && idCell.getCellType() == CellType.NUMERIC ? MSG_ID_CARD_NUMERIC : null;
            rows.add(new RosterRow(r + 1, name, mobile, idCard, error));
        }
        return rows;
    }

    /** 表头识别：按文本匹配三列；识别不到就按 A=姓名、B=手机号、C=身份证号。 */
    static int[] detectColumns(Row header) {
        int name = -1;
        int mobile = -1;
        int idCard = -1;
        for (int c = 0; c < header.getLastCellNum(); c++) {
            String text = cellText(header.getCell(c)).toLowerCase(Locale.ROOT);
            if (text.isEmpty()) {
                continue;
            }
            if (name < 0 && (text.contains("姓名") || text.contains("名字") || text.contains("name"))) {
                name = c;
            } else if (mobile < 0 && (text.contains("手机") || text.contains("电话") || text.contains("mobile"))) {
                mobile = c;
            } else if (idCard < 0 && (text.contains("身份证") || text.contains("证件") || text.contains("idcard"))) {
                idCard = c;
            }
        }
        return new int[]{name < 0 ? 0 : name, mobile < 0 ? 1 : mobile, idCard < 0 ? 2 : idCard};
    }

    /** 单元格文本：文本单元格 trim；数值单元格用 BigDecimal 的 plain string（手机号避免科学计数法）。 */
    static String cellText(Cell cell) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> cell.getStringCellValue().trim();
            case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue()).toPlainString();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> "";
        };
    }

    private static boolean isRowBlank(Row row) {
        for (int c = 0; c < row.getLastCellNum(); c++) {
            if (!cellText(row.getCell(c)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
