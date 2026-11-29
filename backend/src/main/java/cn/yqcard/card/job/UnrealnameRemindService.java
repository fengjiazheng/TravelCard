package cn.yqcard.card.job;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.support.CardConsts;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 每日 09:00 未实名提醒（文档 5.11）：status=0、source_type ∈ {1,2}、开卡 / 领取后第 30 天与第 80 天
 * （DATE(create_time) = today − card.unrealname_remind_days 或 today − (remind_days + 50)）。
 * 订阅消息 + 短信，以「卡 + 提醒类型」去重（t_notify_log 已有同 scene + biz_id 则跳过）。
 * <ul>
 *   <li>个人卡：收件人 openid = 订单用户（只读 t_order.user_id → t_user.openid）；没有手机号（未实名）只发订阅；</li>
 *   <li>兑换码卡：没有持卡人 openid，只发短信：经 channel_order_id 查 t_channel_order.channel_id，
 *       {@link ChannelSpi#findChannel} 取经办人脱敏手机号作为 receiver。</li>
 * </ul>
 */
@Service
public class UnrealnameRemindService {
    private static final Logger log = LoggerFactory.getLogger(UnrealnameRemindService.class);

    private final NotifyService notifyService;
    private final ParamService paramService;
    private final ChannelSpi channelSpi;
    private final JdbcTemplate jdbc;

    public UnrealnameRemindService(NotifyService notifyService, ParamService paramService, ChannelSpi channelSpi,
                                   JdbcTemplate jdbc) {
        this.notifyService = notifyService;
        this.paramService = paramService;
        this.channelSpi = channelSpi;
        this.jdbc = jdbc;
    }

    /** 返回发送条数。 */
    public int run(LocalDate today) {
        int remindDays = paramService.getInt("card.unrealname_remind_days");
        int sent = 0;
        try {
            sent += remindOn(today.minusDays(remindDays), CardScenes.UNREALNAME_REMIND_30, remindDays);
            sent += remindOn(today.minusDays(remindDays + CardScenes.SECOND_REMIND_OFFSET_DAYS),
                    CardScenes.UNREALNAME_REMIND_80, remindDays + CardScenes.SECOND_REMIND_OFFSET_DAYS);
        } catch (RuntimeException e) {
            notifyService.alert(CardScenes.JOB_FAILED, CardScenes.JOB_UNREALNAME_REMIND + ": " + e.getClass().getSimpleName()
                    + " " + e.getMessage());
            throw e;
        }
        log.info("{} 结束，发送 {} 条", CardScenes.JOB_UNREALNAME_REMIND, sent);
        return sent;
    }

    private int remindOn(LocalDate createdOn, String scene, int elapsedDays) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.card_no, c.source_type, c.order_id, c.channel_order_id, "
                + "c.realname_deadline FROM t_card c WHERE c.status = 0 AND c.source_type IN (1, 2) "
                + "AND DATE(c.create_time) = ? ORDER BY c.id LIMIT " + CardConsts.BATCH_SIZE, Date.valueOf(createdOn));
        int sent = 0;
        for (Map<String, Object> row : rows) {
            String cardId = String.valueOf(((Number) row.get("id")).longValue());
            Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_type = 'card' AND biz_id = ?",
                    Integer.class, scene, cardId);
            if (dup != null && dup > 0) {
                continue;
            }
            String tail = Yq.Masks.tail((String) row.get("card_no"), 4);
            String deadline = String.valueOf(row.get("realname_deadline"));
            int sourceType = ((Number) row.get("source_type")).intValue();
            String content;
            if (sourceType == CardStatus.SOURCE_REDEEM) {
                content = "【阳泉文旅卡】您的年卡尚未实名，请于 " + deadline + " 前完成，逾期该兑换码将作废";
            } else {
                content = "【阳泉文旅卡】您的年卡尚未实名，请于 " + deadline + " 前完成，逾期将自动退款";
            }
            if (sourceType == CardStatus.SOURCE_REDEEM) {
                String receiver = unionContactMask(row.get("channel_order_id"));
                if (receiver != null) {
                    notifyService.sms(scene, receiver, content, "card", cardId);
                    sent++;
                }
                continue;
            }
            String openid = openidOfOrder(row.get("order_id"));
            if (openid != null) {
                notifyService.subscribe(scene, openid, "实名提醒",
                        NotifyService.params("cardNoTail", tail, "deadline", deadline, "elapsedDays", elapsedDays,
                                "handling", "逾期将自动退款"),
                        "card", cardId);
                sent++;
            }
        }
        return sent;
    }

    private String openidOfOrder(Object orderId) {
        if (orderId == null) {
            return null;
        }
        List<String> openids = jdbc.queryForList("SELECT u.openid FROM t_order o JOIN t_user u ON u.id = o.user_id "
                + "WHERE o.id = ?", String.class, ((Number) orderId).longValue());
        return openids.isEmpty() ? null : openids.get(0);
    }

    /** 兑换码卡：经团购单找工会经办人的脱敏手机号（ChannelBrief.contactMobileMask）。 */
    private String unionContactMask(Object channelOrderId) {
        if (channelOrderId == null) {
            return null;
        }
        List<Long> channelIds = jdbc.queryForList("SELECT channel_id FROM t_channel_order WHERE id = ?", Long.class,
                ((Number) channelOrderId).longValue());
        if (channelIds.isEmpty()) {
            return null;
        }
        return channelSpi.findChannel(channelIds.get(0)).map(ChannelBrief::contactMobileMask).orElse(null);
    }
}
