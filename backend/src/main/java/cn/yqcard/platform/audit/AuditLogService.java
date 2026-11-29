package cn.yqcard.platform.audit;

import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.Principal;
import cn.yqcard.framework.security.VerifyPrincipal;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

/**
 * 审计日志（t_audit_log，只追加）。关键操作调用 {@link #log}：
 * <pre>
 * auditLog.log("freeze", "card", cardId, beforeJson, afterJson, "冻结原因：风险");
 * </pre>
 * before / after 可传任意可序列化对象或 JSON 字符串，由调用方保证已脱敏（不含明文证件号、手机号）。
 */
@Service
public class AuditLogService {
    public static final int OPERATOR_ADMIN = 1;
    public static final int OPERATOR_VERIFY = 2;
    public static final int OPERATOR_SYSTEM = 3;
    /** 工会经办人（库表注释只有 1/2/3；channel 归入「系统」之外的第四类，B11 审计页按名称展示）。 */
    public static final int OPERATOR_CHANNEL = 4;

    private final AuditLogMapper mapper;
    private final ObjectMapper objectMapper;

    public AuditLogService(AuditLogMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /** 按当前登录态记录操作人；无登录态（定时任务、内部调用）记为系统。 */
    public void log(String action, String targetType, Object targetId, Object before, Object after, String summary) {
        Principal p = AuthContext.currentOrNull();
        int type = OPERATOR_SYSTEM;
        long operatorId = 0L;
        String operatorName = "system";
        if (p instanceof AdminPrincipal admin) {
            type = OPERATOR_ADMIN;
            operatorId = admin.adminId();
            operatorName = admin.name() == null ? admin.account() : admin.name();
        } else if (p instanceof VerifyPrincipal verify) {
            type = OPERATOR_VERIFY;
            operatorId = verify.accountId();
            operatorName = verify.realName() == null ? verify.account() : verify.realName();
        } else if (p instanceof cn.yqcard.framework.security.ChannelPrincipal channel) {
            type = OPERATOR_CHANNEL;
            operatorId = channel.channelId();
            operatorName = "channel:" + channel.channelId();
        }
        write(type, operatorId, operatorName, action, targetType, targetId, before, after, summary);
    }

    /** 定时任务 / 系统动作。 */
    public void logSystem(String action, String targetType, Object targetId, String summary) {
        write(OPERATOR_SYSTEM, 0L, "system", action, targetType, targetId, null, null, summary);
    }

    private void write(int operatorType, long operatorId, String operatorName, String action, String targetType,
                       Object targetId, Object before, Object after, String summary) {
        AuditLogEntity e = new AuditLogEntity();
        e.setOperatorType(operatorType);
        e.setOperatorId(operatorId);
        e.setOperatorName(operatorName);
        e.setAction(action);
        e.setTargetType(targetType);
        e.setTargetId(targetId == null ? "" : String.valueOf(targetId));
        e.setBeforeJson(toJson(before));
        e.setAfterJson(toJson(after));
        e.setSummary(summary);
        e.setTraceId(MDC.get("traceId"));
        e.setIp(currentIp());
        e.setCreateTime(LocalDateTime.now());
        mapper.insert(e);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{\"error\":\"unserializable\"}";
        }
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
        }
        return null;
    }
}
