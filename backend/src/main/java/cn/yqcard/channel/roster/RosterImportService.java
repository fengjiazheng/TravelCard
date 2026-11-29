package cn.yqcard.channel.roster;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.excel.ExcelSupport;
import cn.yqcard.channel.order.ChannelOrderEntity;
import cn.yqcard.channel.order.ChannelOrderService;
import cn.yqcard.channel.roster.vo.RosterErrorVo;
import cn.yqcard.channel.roster.vo.RosterImportResultVo;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.notify.NotifyService;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 名单导入 → 批量开卡（文档 5.3；工会端 #46 与后台 #92 共用）。
 *
 * <p>逐行校验（5.3.2，按顺序，命中即停）→ 本单去重（已有该证件的卡跳过并计入「已存在」）→ 逐行独立事务开卡
 * （{@link RosterRowOpener}，部分成功、不整批回滚）→ 返回统计与错误文件。
 * 入口方法故意不加 @Transactional：整批不能在一个事务里，校验与统计也不需要回滚。
 * 姓名 / 手机号 / 身份证明文只出现在入参与错误文件里，不进日志、审计、接口返回。
 */
@Slf4j
@Service
public class RosterImportService {
    static final String REASON_NAME = "姓名为空或长度不符";
    static final String REASON_MOBILE = "手机号格式错误";
    static final String REASON_ID_CARD = "身份证号格式或校验位错误";
    static final String REASON_DUP_IN_FILE = "文件内重复";
    static final String REASON_SYSTEM = "系统繁忙，开卡失败";
    static final String ALERT_BATCH_OPEN_FAILED = "batch_open_failed";
    static final int MAX_ERRORS_RETURNED = 100;

    private static final String ERROR_DIR = "roster-errors";
    private static final String ERROR_FILE_PREFIX = "/files/" + ERROR_DIR + "/";

    private final RosterExcelReader reader;
    private final RosterRowOpener rowOpener;
    private final ChannelOrderService orderService;
    private final CryptoService crypto;
    private final NotifyService notifyService;
    private final AuditLogService auditLog;
    private final YqProperties properties;
    private final JdbcTemplate jdbc;

    public RosterImportService(RosterExcelReader reader, RosterRowOpener rowOpener, ChannelOrderService orderService,
                               CryptoService crypto, NotifyService notifyService, AuditLogService auditLog,
                               YqProperties properties, JdbcTemplate jdbc) {
        this.reader = reader;
        this.rowOpener = rowOpener;
        this.orderService = orderService;
        this.crypto = crypto;
        this.notifyService = notifyService;
        this.auditLog = auditLog;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    /** 失败行及其原因（错误文件用；reason 不含明文）。 */
    private record Failed(RosterRow row, String reason) {
    }

    /**
     * @param channelId 工会端传本单位 id；后台传 null（不限定单位）
     */
    public RosterImportResultVo importRoster(Long channelId, long orderId, byte[] file, String fileName) {
        ChannelOrderEntity order = channelId == null
                ? orderService.requireById(orderId)
                : orderService.requireOwn(channelId, orderId);
        orderService.requireExecuting(order);
        orderService.requireDeliverMode(order, ChannelStatus.DELIVER_ROSTER);
        List<RosterRow> rows = reader.read(file, fileName);

        List<Failed> failedRows = new ArrayList<>();
        List<RosterErrorVo> errors = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();
        List<RosterRow> pending = new ArrayList<>();
        int existing = 0;
        for (RosterRow row : rows) {
            String reason = row.error() != null ? row.error() : validate(row);
            String hash = null;
            if (reason == null) {
                hash = crypto.sha256Hex(row.idCard());
                if (!seenInFile.add(hash)) {
                    reason = REASON_DUP_IN_FILE;
                }
            }
            if (reason == null && hasCardForIdCard(orderId, hash)) {
                // 重传时按「姓名 + 证件号 + 团购单」去重：已成功的行跳过并计入「已存在」，不进错误文件
                existing++;
                continue;
            }
            if (reason != null) {
                failedRows.add(new Failed(row, reason));
                if (errors.size() < MAX_ERRORS_RETURNED) {
                    errors.add(new RosterErrorVo(row.rowNo(), reason, maskValue(reason, row)));
                }
                continue;
            }
            pending.add(row);
        }

        int success = 0;
        for (RosterRow row : pending) {
            try {
                rowOpener.open(order, row.name(), row.mobile(), row.idCard());
                success++;
            } catch (BizException e) {
                // 卡模块的拒绝原因（如「该身份证已持有 2 张卡」）直接采用
                addFailure(failedRows, errors, row, e.getMessage());
            } catch (RuntimeException e) {
                log.error("名单导入第 {} 行开卡异常 orderNo={}", row.rowNo(), order.getOrderNo(), e);
                notifyService.alert(ALERT_BATCH_OPEN_FAILED,
                        "团购单 " + order.getOrderNo() + " 第 " + row.rowNo() + " 行开卡异常");
                addFailure(failedRows, errors, row, REASON_SYSTEM);
            }
        }

        String errorFileUrl = failedRows.isEmpty() ? null : writeErrorFile(order, failedRows);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("total", rows.size());
        after.put("success", success);
        after.put("failed", failedRows.size());
        after.put("existing", existing);
        auditLog.log("channel_import", "channel_order", orderId, null, after,
                "名单导入：成功 " + success + "，失败 " + failedRows.size() + "，已存在 " + existing);
        log.info("名单导入 orderNo={} total={} success={} failed={} existing={}", order.getOrderNo(), rows.size(),
                success, failedRows.size(), existing);
        return new RosterImportResultVo(rows.size(), success, failedRows.size(), existing, errors, errorFileUrl);
    }

    // ---------- 内部 ----------

    private static void addFailure(List<Failed> failedRows, List<RosterErrorVo> errors, RosterRow row, String reason) {
        failedRows.add(new Failed(row, reason));
        if (errors.size() < MAX_ERRORS_RETURNED) {
            errors.add(new RosterErrorVo(row.rowNo(), reason, maskValue(reason, row)));
        }
    }

    /** 文档 5.3.2 规则 1~4（按顺序，命中即停）；规则 5 / 6 分别由卡模块与本单去重负责。 */
    static String validate(RosterRow row) {
        if (!Yq.IdCards.isValidName(row.name())) {
            return REASON_NAME;
        }
        if (!Yq.IdCards.isValidMobile(row.mobile())) {
            return REASON_MOBILE;
        }
        if (!Yq.IdCards.isValidIdCard(row.idCard())) {
            return REASON_ID_CARD;
        }
        return null;
    }

    /** 本团购单内该证件是否已成功开过卡（任意状态都算，避免同一人重复开卡）。 */
    private boolean hasCardForIdCard(long orderId, String idCardHash) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id"
                        + " WHERE c.channel_order_id = ? AND h.id_card_hash = ?", Integer.class, orderId, idCardHash);
        return n != null && n > 0;
    }

    /** errors[].value 脱敏：按失败原因给脱敏姓名 / 手机号 / 身份证。 */
    static String maskValue(String reason, RosterRow row) {
        String r = reason == null ? "" : reason;
        if (r.contains("手机号")) {
            return Yq.Masks.mobile(row.mobile());
        }
        if (r.contains("身份证") || r.contains("证件")) {
            return Yq.Masks.idCard(row.idCard());
        }
        return Yq.Masks.name(row.name());
    }

    /** 错误文件：原模板三列 + 失败原因；数据行是失败行原文（职工修正后要重传），落盘到上传目录。 */
    private String writeErrorFile(ChannelOrderEntity order, List<Failed> failedRows) {
        Workbook workbook = ExcelSupport.newWorkbook("错误行", false);
        Sheet sheet = workbook.getSheetAt(0);
        int row = ExcelSupport.writeHeader(sheet, ExcelSupport.headerRow(sheet),
                Arrays.asList("姓名", "手机号", "身份证号", "失败原因"));
        for (Failed failed : failedRows) {
            row = ExcelSupport.writeRow(sheet, row, Arrays.asList(failed.row().name(), failed.row().mobile(),
                    failed.row().idCard(), failed.reason()));
        }
        byte[] bytes = ExcelSupport.toBytes(workbook);
        String fileName = "err_" + order.getOrderNo() + "_" + ExcelSupport.timestamp() + ".xlsx";
        Path dir = Paths.get(properties.getUpload().getDir(), ERROR_DIR);
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(fileName), bytes);
        } catch (IOException e) {
            throw new UncheckedIOException("写入名单错误文件失败", e);
        }
        return ERROR_FILE_PREFIX + fileName;
    }
}
