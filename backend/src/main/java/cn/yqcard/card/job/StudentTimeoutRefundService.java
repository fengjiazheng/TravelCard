package cn.yqcard.card.job;

import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.common.Yq;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 每日 02:20 学生证超期退款（文档 5.11 / 5.4.3）：status=5、实名行 verify_status=2 且
 * verify_time + student.decide_days 天 ≤ now、order_id 非空的卡 → 逐卡 {@link TradeSpi#autoRefundStudentRejected}
 * （TradeSpi 内部判断退款是否已在进行 / 已完成；单卡异常 catch 住继续）。
 */
@Service
public class StudentTimeoutRefundService {
    private static final Logger log = LoggerFactory.getLogger(StudentTimeoutRefundService.class);

    private final TradeSpi tradeSpi;
    private final ParamService paramService;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;

    public StudentTimeoutRefundService(TradeSpi tradeSpi, ParamService paramService, AuditLogService auditLog,
                                       NotifyService notifyService, JdbcTemplate jdbc) {
        this.tradeSpi = tradeSpi;
        this.paramService = paramService;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
    }

    /** 返回处理的卡数。 */
    public int run() {
        return run(Yq.now());
    }

    int run(java.time.LocalDateTime now) {
        int decideDays = paramService.getInt("student.decide_days");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.order_id FROM t_card c "
                        + "JOIN t_card_holder h ON h.id = c.holder_id "
                        + "WHERE c.status = 5 AND h.verify_status = 2 AND h.verify_time IS NOT NULL "
                        + "AND h.verify_time + INTERVAL ? DAY <= ? AND c.order_id IS NOT NULL "
                        + "ORDER BY c.id LIMIT " + CardConsts.BATCH_SIZE,
                decideDays, java.sql.Timestamp.valueOf(now));
        int handled = 0;
        int failed = 0;
        for (Map<String, Object> row : rows) {
            long cardId = ((Number) row.get("id")).longValue();
            long orderId = ((Number) row.get("order_id")).longValue();
            try {
                tradeSpi.autoRefundStudentRejected(cardId, orderId);
                handled++;
            } catch (RuntimeException e) {
                failed++;
                log.error("学生证超期退款失败 cardId={} orderId={} {}", cardId, orderId, e.toString());
                notifyService.alert(CardScenes.JOB_FAILED, CardScenes.JOB_STUDENT_TIMEOUT_REFUND + ": cardId=" + cardId
                        + " reason=" + e.getClass().getSimpleName());
            }
        }
        auditLog.logSystem("job_student_timeout_refund", "card", null, "处理 " + handled + " 张，失败 " + failed + " 张");
        log.info("{} 结束，处理 {} 张，失败 {} 张", CardScenes.JOB_STUDENT_TIMEOUT_REFUND, handled, failed);
        return handled;
    }
}
