package cn.yqcard.card.job;

import cn.yqcard.card.service.CardService;
import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.common.Yq;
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
 * 每日 00:10 卡到期处理 + 到期提醒（文档 5.11）。
 * <ul>
 *   <li>status=1 且 expire_date &lt; today → 2（{@link CardService#markExpired}，分批可重跑）；</li>
 *   <li>status=1 且 expire_date ∈ {today+30, today+7, today+1} → 订阅消息「年卡到期提醒」（scene expire_remind，params 带 days）；
 *       去重：t_notify_log 当天已有同 scene + biz_id + 同 days 的记录则跳过（只读）。</li>
 * </ul>
 */
@Service
public class CardExpireService {
    private static final Logger log = LoggerFactory.getLogger(CardExpireService.class);
    static final int[] REMIND_DAYS = {30, 7, 1};

    private final CardService cardService;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;

    public CardExpireService(CardService cardService, NotifyService notifyService, JdbcTemplate jdbc) {
        this.cardService = cardService;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
    }

    /** 返回发送的提醒条数。 */
    public int run(LocalDate today) {
        int expired = cardService.markExpired(today);
        int reminded = 0;
        try {
            for (int days : REMIND_DAYS) {
                reminded += remind(today, days);
            }
        } catch (RuntimeException e) {
            notifyService.alert(CardScenes.JOB_FAILED, CardScenes.JOB_EXPIRE + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
            throw e;
        }
        log.info("{} 结束，到期 {} 张，提醒 {} 条", CardScenes.JOB_EXPIRE, expired, reminded);
        return reminded;
    }

    private int remind(LocalDate today, int days) {
        LocalDate expire = today.plusDays(days);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.card_no, h.openid "
                + "FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                + "WHERE c.status = 1 AND c.expire_date = ? AND h.openid IS NOT NULL ORDER BY c.id LIMIT " + CardConsts.BATCH_SIZE,
                Date.valueOf(expire));
        int sent = 0;
        for (Map<String, Object> row : rows) {
            String cardId = String.valueOf(((Number) row.get("id")).longValue());
            // NotifyService 把 params 按键名排序后渲染成 key=value 换行文本，days 前后都是换行
            Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_type = 'card' "
                            + "AND biz_id = ? AND create_time >= ? AND content LIKE ?",
                    Integer.class, CardScenes.EXPIRE_REMIND, cardId, Date.valueOf(today), "%\ndays=" + days + "\n%");
            if (dup != null && dup > 0) {
                continue;
            }
            notifyService.subscribe(CardScenes.EXPIRE_REMIND, (String) row.get("openid"), "年卡到期提醒",
                    NotifyService.params("cardNoTail", Yq.Masks.tail((String) row.get("card_no"), 4),
                            "expireDate", expire.toString(), "days", days, "entry", "请及时续费"),
                    "card", cardId);
            sent++;
        }
        return sent;
    }
}
