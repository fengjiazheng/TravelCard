package cn.yqcard.channel.excel;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.order.ChannelOrderEntity;
import cn.yqcard.channel.order.ChannelOrderService;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 工会进度对账单导出（文档 7.2.3 #49，附录 D.4）。
 *
 * <p>只读 t_card / t_card_holder（JdbcTemplate，不依赖 CardSpi）；只有卡号后 4 位与脱敏姓名，
 * 不含完整身份证号与手机号；文件带「内部」水印，直接写响应、不落盘。
 */
@Slf4j
@Service
public class ChannelStatementExportService {
    static final String SHEET_NAME = "对账单";
    static final String STATUS_PENDING = "未激活";
    static final String STATUS_ACTIVE = "已激活";
    static final String STATUS_VOID = "已作废";

    private final ChannelOrderService orderService;
    private final JdbcTemplate jdbc;
    private final CryptoService crypto;
    private final AuditLogService auditLog;

    public ChannelStatementExportService(ChannelOrderService orderService, JdbcTemplate jdbc, CryptoService crypto,
                                         AuditLogService auditLog) {
        this.orderService = orderService;
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.auditLog = auditLog;
    }

    /** 导出文件：文件名 + 内容。 */
    public record StatementFile(String filename, byte[] content) {
    }

    public StatementFile export(long channelId, long orderId) {
        ChannelOrderEntity order = orderService.requireOwn(channelId, orderId);
        orderService.requirePaid(order);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT c.card_no, c.status, c.activate_time, c.expire_date, c.verify_count, h.real_name"
                        + " FROM t_card c LEFT JOIN t_card_holder h ON h.id = c.holder_id"
                        + " WHERE c.channel_order_id = ? ORDER BY c.id", orderId);

        Workbook workbook = ExcelSupport.newWorkbook(SHEET_NAME, true);
        Sheet sheet = workbook.getSheetAt(0);
        int row = ExcelSupport.writeHeader(sheet, ExcelSupport.headerRow(sheet),
                Arrays.asList("卡号后 4 位", "持卡人", "激活状态", "激活日期", "有效期至", "累计核销次数"));
        for (Map<String, Object> r : rows) {
            row = ExcelSupport.writeRow(sheet, row, Arrays.asList(
                    Yq.Masks.tail((String) r.get("card_no"), 4),
                    maskName(r.get("real_name")),
                    activationName(((Number) r.get("status")).intValue()),
                    localDate(r.get("activate_time")),
                    localDate(r.get("expire_date")),
                    ((Number) r.get("verify_count")).intValue()));
        }
        byte[] bytes = ExcelSupport.toBytes(workbook);
        String filename = "对账单_" + order.getOrderNo() + "_" + ExcelSupport.timestamp() + ".xlsx";
        auditLog.log("channel_statement_export", "channel_order", orderId, null, Map.of("count", rows.size()),
                "工会经办人导出对账单 " + rows.size() + " 行（单位 " + channelId + "）");
        log.info("对账单导出 orderNo={} rows={}", order.getOrderNo(), rows.size());
        return new StatementFile(filename, bytes);
    }

    /** 激活状态映射：0 未激活；1 / 2 / 3 / 5 已激活；4 / 6 已作废。 */
    static String activationName(int status) {
        return switch (status) {
            case ChannelStatus.CARD_PENDING_REALNAME -> STATUS_PENDING;
            case ChannelStatus.CARD_ACTIVE, ChannelStatus.CARD_EXPIRED, ChannelStatus.CARD_FROZEN,
                 ChannelStatus.CARD_REVIEWING -> STATUS_ACTIVE;
            default -> STATUS_VOID;
        };
    }

    /** real_name 是 AES 密文：解密后套脱敏姓名；为空或解不开则留空。 */
    private String maskName(Object encrypted) {
        if (encrypted == null || ((String) encrypted).isBlank()) {
            return "";
        }
        try {
            return Yq.Masks.name(crypto.decrypt((String) encrypted));
        } catch (IllegalStateException e) {
            log.warn("对账单导出：持卡人姓名解密失败，按空处理");
            return "";
        }
    }

    private static LocalDate localDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate d) {
            return d;
        }
        if (value instanceof LocalDateTime t) {
            return t.toLocalDate();
        }
        if (value instanceof Timestamp t) {
            return t.toLocalDateTime().toLocalDate();
        }
        if (value instanceof Date d) {
            return d.toLocalDate();
        }
        return null;
    }
}
