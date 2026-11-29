package cn.yqcard.card.job;

import cn.yqcard.card.service.CardService;
import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 每日 02:10 兑换码卡作废（文档 5.11 / 5.2.4）：source_type=2、status=0、realname_deadline &lt; today 的卡
 * → 逐卡 {@link CardService#voidForUnrealname}（卡置 6、码置 2）；按团购单汇总数量后给工会经办人发短信
 * （scene redeem_void_union，receiver 用脱敏手机号）。
 */
@Service
public class CardRedeemVoidService {
    private static final Logger log = LoggerFactory.getLogger(CardRedeemVoidService.class);
    static final String REASON = "领取后超 90 天未实名";

    private final CardService cardService;
    private final ChannelSpi channelSpi;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;

    public CardRedeemVoidService(CardService cardService, ChannelSpi channelSpi, AuditLogService auditLog,
                                 NotifyService notifyService, JdbcTemplate jdbc) {
        this.cardService = cardService;
        this.channelSpi = channelSpi;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
    }

    /** 返回作废的卡数。 */
    public int run(LocalDate today) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.channel_order_id FROM t_card c "
                        + "WHERE c.source_type = 2 AND c.status = 0 AND c.realname_deadline < ? ORDER BY c.id LIMIT "
                        + CardConsts.BATCH_SIZE,
                Date.valueOf(today));
        Map<String, Integer> byOrder = new LinkedHashMap<>();
        int voided = 0;
        int failed = 0;
        for (Map<String, Object> row : rows) {
            long cardId = ((Number) row.get("id")).longValue();
            try {
                cardService.voidForUnrealname(cardId, REASON);
                voided++;
                Object channelOrderId = row.get("channel_order_id");
                if (channelOrderId != null) {
                    byOrder.merge(String.valueOf(((Number) channelOrderId).longValue()), 1, Integer::sum);
                }
            } catch (RuntimeException e) {
                failed++;
                log.error("兑换码卡作废失败 cardId={} {}", cardId, e.toString());
                notifyService.alert(CardScenes.JOB_FAILED, CardScenes.JOB_REDEEM_VOID + ": cardId=" + cardId
                        + " reason=" + e.getClass().getSimpleName());
            }
        }
        for (Map.Entry<String, Integer> e : byOrder.entrySet()) {
            notifyUnion(e.getKey(), e.getValue());
        }
        auditLog.logSystem("job_redeem_void", "card", null, "作废 " + voided + " 张，失败 " + failed + " 张");
        log.info("{} 结束，作废 {} 张，失败 {} 张", CardScenes.JOB_REDEEM_VOID, voided, failed);
        return voided;
    }

    /** 团购单号 + 数量 → 工会经办人短信（附录 D.1「兑换码作废通知（工会）」）。 */
    private void notifyUnion(String channelOrderId, int count) {
        List<Map<String, Object>> orders = jdbc.queryForList("SELECT order_no, channel_id FROM t_channel_order WHERE id = ?",
                Long.parseLong(channelOrderId));
        if (orders.isEmpty()) {
            return;
        }
        Map<String, Object> order = orders.get(0);
        String receiver = channelSpi.findChannel(((Number) order.get("channel_id")).longValue())
                .map(ChannelBrief::contactMobileMask).orElse(null);
        if (receiver == null) {
            return;
        }
        notifyService.sms(CardScenes.REDEEM_VOID_UNION, receiver,
                "【阳泉文旅卡】贵单位团购单 " + order.get("order_no") + " 有 " + count
                        + " 个兑换码因领取后超 90 天未实名已作废，如有疑问请联系运营。",
                "channel_order", channelOrderId);
    }
}
