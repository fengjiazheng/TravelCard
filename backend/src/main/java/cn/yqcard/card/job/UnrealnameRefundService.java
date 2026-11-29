package cn.yqcard.card.job;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 每日 02:00 个人卡未实名退款（文档 5.11）：source_type=1、status=0、realname_deadline &lt; today、order_id 非空的卡
 * → 逐卡 {@link TradeSpi#autoRefundUnrealname}（退款与卡置退款由 trade 完成；单卡异常 catch 住继续，最后汇总告警）。
 * 幂等：卡被置为已退款后不再满足 status=0。
 */
@Service
public class UnrealnameRefundService {
    private static final Logger log = LoggerFactory.getLogger(UnrealnameRefundService.class);

    private final TradeSpi tradeSpi;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;

    public UnrealnameRefundService(TradeSpi tradeSpi, AuditLogService auditLog, NotifyService notifyService,
                                   JdbcTemplate jdbc) {
        this.tradeSpi = tradeSpi;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
    }

    /** 返回处理的卡数。 */
    public int run(LocalDate today) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.order_id FROM t_card c "
                        + "WHERE c.source_type = 1 AND c.status = 0 AND c.realname_deadline < ? AND c.order_id IS NOT NULL "
                        + "ORDER BY c.id LIMIT " + CardConsts.BATCH_SIZE,
                Date.valueOf(today));
        int handled = 0;
        int failed = 0;
        for (Map<String, Object> row : rows) {
            long cardId = ((Number) row.get("id")).longValue();
            long orderId = ((Number) row.get("order_id")).longValue();
            try {
                tradeSpi.autoRefundUnrealname(cardId, orderId);
                handled++;
            } catch (RuntimeException e) {
                failed++;
                log.error("未实名退款失败 cardId={} orderId={} {}", cardId, orderId, e.toString());
                notifyService.alert(CardScenes.JOB_FAILED, CardScenes.JOB_UNREALNAME_REFUND + ": cardId=" + cardId
                        + " reason=" + e.getClass().getSimpleName());
            }
        }
        auditLog.logSystem("job_unrealname_refund", "card", null, "处理 " + handled + " 张，失败 " + failed + " 张");
        log.info("{} 结束，处理 {} 张，失败 {} 张", CardScenes.JOB_UNREALNAME_REFUND, handled, failed);
        return handled;
    }
}
