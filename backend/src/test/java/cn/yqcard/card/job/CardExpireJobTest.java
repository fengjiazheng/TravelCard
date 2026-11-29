package cn.yqcard.card.job;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 每日 00:10 卡到期处理 + 到期提醒（文档 5.11）：只动已过期的有效卡；第 30 / 7 / 1 天各一条提醒；重跑不重复。 */
class CardExpireJobTest extends TradeCardTestBase {
    @Autowired
    CardExpireService service;

    private long activeCardExpiringOn(String user, LocalDate expire) throws Exception {
        long userId = userId(user);
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "到期人", newIdCard(), "139" + String.format("%08d", userId % 100000000));
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", expire, cardId);
        return cardId;
    }

    private int reminds(long cardId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_type = 'card' AND biz_id = ?",
                Integer.class, CardScenes.EXPIRE_REMIND, String.valueOf(cardId));
    }

    @Test
    void marksOnlyExpiredActiveCardsAndRemindsOn3071Days() throws Exception {
        LocalDate today = cn.yqcard.common.Yq.today();
        String tag = tag();
        long expired = activeCardExpiringOn("ce-exp-" + tag, today.minusDays(1));
        long d30 = activeCardExpiringOn("ce-30-" + tag, today.plusDays(30));
        long d7 = activeCardExpiringOn("ce-7-" + tag, today.plusDays(7));
        long d1 = activeCardExpiringOn("ce-1-" + tag, today.plusDays(1));
        long d20 = activeCardExpiringOn("ce-20-" + tag, today.plusDays(20));
        long frozen = activeCardExpiringOn("ce-frozen-" + tag, today.minusDays(3));
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", frozen);
        long pending = newPendingCard(userId("ce-pending-" + tag), CardStatus.CHANNEL_CITIZEN);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.minusDays(1), pending);

        int reminded = service.run(today);

        assertThat(card(expired).getStatus()).isEqualTo(CardStatus.EXPIRED);
        assertThat(card(frozen).getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(card(pending).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        for (long id : new long[]{d30, d7, d1, d20}) {
            assertThat(card(id).getStatus()).isEqualTo(CardStatus.ACTIVE);
        }
        assertThat(reminds(d30)).isEqualTo(1);
        assertThat(reminds(d7)).isEqualTo(1);
        assertThat(reminds(d1)).isEqualTo(1);
        assertThat(reminds(d20)).isZero();
        assertThat(reminds(expired)).isZero();
        assertThat(reminded).isGreaterThanOrEqualTo(3);
        List<String> contents = jdbc.queryForList("SELECT content FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.EXPIRE_REMIND, String.valueOf(d30));
        assertThat(contents.get(0)).contains("days=30").contains("expireDate=" + today.plusDays(30)).contains("cardNoTail=");
        assertThat(jdbc.queryForObject("SELECT title FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.EXPIRE_REMIND, String.valueOf(d1))).isEqualTo("年卡到期提醒");
        assertThat(jdbc.queryForObject("SELECT receiver FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.EXPIRE_REMIND, String.valueOf(d30))).startsWith("mock_mockce-30-");

        // 重跑：已过期的不再处理，提醒不重复发
        service.run(today);
        assertThat(card(expired).getStatus()).isEqualTo(CardStatus.EXPIRED);
        assertThat(reminds(d30)).isEqualTo(1);
        assertThat(reminds(d7)).isEqualTo(1);
        assertThat(reminds(d1)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'card_expired'", Integer.class))
                .isGreaterThanOrEqualTo(1);
    }

    @Test
    void reminderWithoutOpenidIsSkipped() throws Exception {
        LocalDate today = cn.yqcard.common.Yq.today();
        String tag = tag();
        long userId = userId("ce-noopen-" + tag);
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "无openid", newIdCard(), "13913000001");
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.plusDays(30), cardId);
        jdbc.update("UPDATE t_card_holder SET openid = NULL WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)", cardId);
        service.run(today);
        assertThat(reminds(cardId)).isZero();
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
    }
}
