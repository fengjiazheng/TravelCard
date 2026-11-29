package cn.yqcard.platform.auditlog;

import java.time.LocalDateTime;

/**
 * 审计日志（#95）。before / after 为已脱敏的 JSON 字符串。
 */
public record AuditLogVo(Long id, Integer operatorType, Long operatorId, String operatorName, String action,
                         String targetType, String targetId, String summary, String ip, LocalDateTime createTime,
                         String beforeJson, String afterJson) {
}
