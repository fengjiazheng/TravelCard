package cn.yqcard.platform.auditlog;

import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.platform.audit.AuditLogEntity;
import cn.yqcard.platform.audit.AuditLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 审计日志查询（文档 4.4 B11、7.2.4 #95）。日志只读：本模块不提供任何写接口。
 */
@Service
public class AuditLogQueryService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AuditLogMapper mapper;
    private final AuditLogMasker masker;

    public AuditLogQueryService(AuditLogMapper mapper, AuditLogMasker masker) {
        this.mapper = mapper;
        this.masker = masker;
    }

    /**
     * @param startTime 开始时间（含）；接受 yyyy-MM-dd HH:mm:ss、ISO、yyyy-MM-dd
     * @param endTime   结束时间（含）；只给日期时取当天 23:59:59
     */
    public PageResult<AuditLogVo> page(String startTime, String endTime, Long operatorId, String action,
                                       String targetType, String targetId, Long pageNo, Long pageSize) {
        LocalDateTime start = parse(startTime, false);
        LocalDateTime end = parse(endTime, true);
        Page<AuditLogEntity> page = mapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(),
                new LambdaQueryWrapper<AuditLogEntity>()
                        .ge(start != null, AuditLogEntity::getCreateTime, start)
                        .le(end != null, AuditLogEntity::getCreateTime, end)
                        .eq(operatorId != null, AuditLogEntity::getOperatorId, operatorId)
                        .eq(notBlank(action), AuditLogEntity::getAction, notBlank(action) ? action.trim() : null)
                        .eq(notBlank(targetType), AuditLogEntity::getTargetType, notBlank(targetType) ? targetType.trim() : null)
                        .eq(notBlank(targetId), AuditLogEntity::getTargetId, notBlank(targetId) ? targetId.trim() : null)
                        .orderByDesc(AuditLogEntity::getId));
        List<AuditLogVo> list = new ArrayList<>(page.getRecords().size());
        for (AuditLogEntity e : page.getRecords()) {
            list.add(new AuditLogVo(e.getId(), e.getOperatorType(), e.getOperatorId(), e.getOperatorName(),
                    e.getAction(), e.getTargetType(), e.getTargetId(), e.getSummary(), e.getIp(), e.getCreateTime(),
                    masker.mask(e.getBeforeJson()), masker.mask(e.getAfterJson())));
        }
        return PageResult.of(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static LocalDateTime parse(String text, boolean endOfDay) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.trim();
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            // 继续尝试其它格式
        }
        try {
            return LocalDateTime.parse(value, DATE_TIME);
        } catch (DateTimeParseException ignored) {
            // 继续尝试其它格式
        }
        try {
            LocalDate date = LocalDate.parse(value);
            return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
        } catch (DateTimeParseException e) {
            throw BizException.param("时间格式应为 yyyy-MM-dd HH:mm:ss 或 yyyy-MM-dd");
        }
    }
}
