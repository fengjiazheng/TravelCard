package cn.yqcard.card.job;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.support.CardScenes;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.framework.spi.TradeSpi;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * card 的其余 4 个定时任务（文档 5.11 / 9.3 用例 9、15、16）：未实名提醒（第 30 / 80 天）、个人卡未实名退款（调 TradeSpi）、
 * 兑换码卡作废（卡 6 + 调 ChannelSpi + 工会短信）、学生证超期退款（驳回满 7 天才调 TradeSpi）。
 * 跨模块 SPI 用 @Import 的记录桩替代 JDBC 替身。
 */
@Import(CardJobsTest.RecordingSpis.class)
class CardJobsTest extends TradeCardTestBase {
    /** 记录 TradeSpi / ChannelSpi 调用的测试桩。 */
    @Primary
    @Component
    static class RecordingSpis implements TradeSpi, ChannelSpi {
        final List<Long> unrealnameRefunded = new CopyOnWriteArrayList<>();
        final List<Long> studentRefunded = new CopyOnWriteArrayList<>();
        final List<Long> voided = new CopyOnWriteArrayList<>();

        @Override
        public void autoRefundUnrealname(long cardId, long orderId) {
            unrealnameRefunded.add(cardId);
        }

        @Override
        public void autoRefundStudentRejected(long cardId, long orderId) {
            studentRefunded.add(cardId);
        }

        @Override
        public void releaseStock(long priceRuleId, int qty) {
        }

        @Override
        public void voidRedeemCodeByCard(long cardId, String reason) {
            voided.add(cardId);
        }

        @Override
        public Optional<ChannelBrief> findChannel(long channelId) {
            return jdbc.query("SELECT * FROM t_channel WHERE id = ?", (rs, n) -> new ChannelBrief(
                    rs.getLong("id"), rs.getString("channel_name"), rs.getInt("unit_type"), rs.getString("contact_name"),
                    cn.yqcard.common.Yq.Masks.mobile(crypto.decrypt(rs.getString("contact_mobile"))),
                    rs.getString("invite_code"), rs.getInt("status")), channelId).stream().findFirst();
        }

        @Autowired
        void wire(org.springframework.jdbc.core.JdbcTemplate jdbcTemplate, CryptoService cryptoService) {
            this.jdbc = jdbcTemplate;
            this.crypto = cryptoService;
        }

        private org.springframework.jdbc.core.JdbcTemplate jdbc;
        private CryptoService crypto;
    }

    @Autowired
    RecordingSpis spis;
    @Autowired
    UnrealnameRemindService remindService;
    @Autowired
    UnrealnameRefundService refundService;
    @Autowired
    CardRedeemVoidService voidService;
    @Autowired
    StudentTimeoutRefundService studentService;

    private int notifies(String scene, String cardId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_type = 'card' AND biz_id = ?",
                Integer.class, scene, cardId);
    }

    /** 造一个工会单位 + 团购单，返回团购单 id（供兑换码卡关联）。 */
    private long channelOrder(String tag) {
        String mobile = "13913" + String.format("%06d", Math.floorMod(tag.hashCode(), 1000000));
        jdbc.update("INSERT INTO t_channel (channel_name, unit_type, contact_name, contact_mobile, contact_mobile_tail, "
                        + "invite_code, status) VALUES (?, 1, '李四', ?, ?, ?, 1)",
                "工会" + tag, crypto.encrypt(mobile), mobile.substring(mobile.length() - 4), "YQ" + tag);
        long channelId = jdbc.queryForObject("SELECT MAX(id) FROM t_channel", Long.class);
        jdbc.update("INSERT INTO t_channel_order (order_no, channel_id, channel_name, product_id, card_qty, unit_price, "
                        + "total_amount, deliver_mode, source, status) VALUES (?, ?, ?, 1, 10, 93.00, 930.00, 1, 1, 2)",
                "GH" + tag, channelId, "工会" + tag);
        return jdbc.queryForObject("SELECT MAX(id) FROM t_channel_order", Long.class);
    }

    @Test
    void unrealnameRemindOnDay30And80Only() throws Exception {
        LocalDate today = cn.yqcard.common.Yq.today();
        String tag = tag();
        long userId = userId("cj-rem-" + tag);
        long d30 = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        long d80 = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        long d31 = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        jdbc.update("UPDATE t_card SET create_time = ? WHERE id = ?", today.minusDays(30).atTime(10, 0), d30);
        jdbc.update("UPDATE t_card SET create_time = ? WHERE id = ?", today.minusDays(80).atTime(10, 0), d80);
        jdbc.update("UPDATE t_card SET create_time = ? WHERE id = ?", today.minusDays(31).atTime(10, 0), d31);
        long channelOrderId = channelOrder(tag);
        long redeem = cardSpi.createPendingCardFromRedeem(channelOrderId, 1);
        jdbc.update("UPDATE t_card SET create_time = ? WHERE id = ?", today.minusDays(30).atTime(10, 0), redeem);

        int sent = remindService.run(today);

        assertThat(notifies(CardScenes.UNREALNAME_REMIND_30, String.valueOf(d30))).isEqualTo(1);
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_80, String.valueOf(d80))).isEqualTo(1);
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_30, String.valueOf(d31))).isZero();
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_80, String.valueOf(d31))).isZero();
        // 个人卡：订阅消息给订单用户；兑换码卡：短信给工会经办人（脱敏号码）
        assertThat(jdbc.queryForObject("SELECT channel FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(d30))).isEqualTo("subscribe");
        assertThat(jdbc.queryForObject("SELECT receiver FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(d30))).startsWith("mock_mockcj-rem-");
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(d30))).contains("逾期将自动退款");
        assertThat(jdbc.queryForObject("SELECT channel FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(redeem))).isEqualTo("sms");
        assertThat(jdbc.queryForObject("SELECT receiver FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(redeem))).startsWith("139 **** ");
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = ? AND biz_id = ?",
                String.class, CardScenes.UNREALNAME_REMIND_30, String.valueOf(redeem))).contains("逾期该兑换码将作废");
        assertThat(sent).isGreaterThanOrEqualTo(3);

        // 重跑不重复
        remindService.run(today);
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_30, String.valueOf(d30))).isEqualTo(1);
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_80, String.valueOf(d80))).isEqualTo(1);
        assertThat(notifies(CardScenes.UNREALNAME_REMIND_30, String.valueOf(redeem))).isEqualTo(1);
    }

    @Test
    void unrealnameRefundJobOnlyForExpiredPersonalCards() throws Exception {
        LocalDate today = cn.yqcard.common.Yq.today();
        String tag = tag();
        long userId = userId("cj-ref-" + tag);
        long personal = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today.minusDays(1), personal);
        long notYet = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today, notYet); // 截止日当天不算超期
        long channelOrderId = channelOrder(tag);
        long redeem = cardSpi.createPendingCardFromRedeem(channelOrderId, 1);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today.minusDays(5), redeem);
        long realnamed = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "已实名", newIdCard(), "13914000001");
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today.minusDays(5), realnamed);

        int handled = refundService.run(today);

        assertThat(spis.unrealnameRefunded).containsExactly(personal);
        assertThat(handled).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'job_unrealname_refund'",
                Integer.class)).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT summary FROM t_audit_log WHERE action = 'job_unrealname_refund' ORDER BY id DESC LIMIT 1",
                String.class)).contains("处理 1 张");
    }

    @Test
    void redeemVoidJobVoidsCardsCodesAndNotifiesUnion() throws Exception {
        LocalDate today = cn.yqcard.common.Yq.today();
        String tag = tag();
        long channelOrderId = channelOrder(tag);
        long overdue = cardSpi.createPendingCardFromRedeem(channelOrderId, 1);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today.minusDays(1), overdue);
        long fine = cardSpi.createPendingCardFromRedeem(channelOrderId, 1);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today, fine);
        long personal = newPendingCard(userId("cj-void-" + tag), CardStatus.CHANNEL_CITIZEN);
        jdbc.update("UPDATE t_card SET realname_deadline = ? WHERE id = ?", today.minusDays(1), personal);

        int voided = voidService.run(today);

        assertThat(card(overdue).getStatus()).isEqualTo(CardStatus.VOID);
        assertThat(spis.voided).containsExactly(overdue);
        assertThat(card(fine).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(card(personal).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'card_void_unrealname' AND target_id = ?",
                Integer.class, String.valueOf(overdue))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = ? AND biz_type = 'channel_order' "
                + "AND biz_id = ?", Integer.class, CardScenes.REDEEM_VOID_UNION, String.valueOf(channelOrderId))).isEqualTo(1);
        String sms = jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = ? AND biz_type = 'channel_order' "
                + "AND biz_id = ?", String.class, CardScenes.REDEEM_VOID_UNION, String.valueOf(channelOrderId));
        assertThat(sms).contains("GH" + tag).contains("有 1 个兑换码").contains("已作废");
        assertThat(voided).isGreaterThanOrEqualTo(1);
        // 重跑：已作废的不再处理
        voidService.run(today);
        assertThat(spis.voided).hasSize(1);
    }

    @Test
    void studentTimeoutRefundOnlyAfterDecideDays() throws Exception {
        String tag = tag();
        // 驳回满 7 天（verify_time = 8 天前）→ 调 TradeSpi
        long userId = userId("cj-stu-" + tag);
        long overdue = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(overdue, userId, openid,
                new cn.yqcard.card.service.HolderService.RealnameCmd("学生", newIdCard(), "13915000001"));
        jdbc.update("UPDATE t_card_holder SET verify_status = 2, verify_time = ? WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", LocalDateTime.now().minusDays(8), overdue);
        // 驳回 6 天 → 不调
        long userId2 = userId("cj-stu2-" + tag);
        long recent = newPendingCard(userId2, CardStatus.CHANNEL_STUDENT);
        String openid2 = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId2);
        holderService.realname(recent, userId2, openid2,
                new cn.yqcard.card.service.HolderService.RealnameCmd("学生", newIdCard(), "13915000002"));
        jdbc.update("UPDATE t_card_holder SET verify_status = 2, verify_time = ? WHERE id = "
                + "(SELECT holder_id FROM t_card WHERE id = ?)", LocalDateTime.now().minusDays(6), recent);
        // 审核中但未驳回 → 不调
        long userId3 = userId("cj-stu3-" + tag);
        long pendingReview = newPendingCard(userId3, CardStatus.CHANNEL_STUDENT);
        String openid3 = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId3);
        holderService.realname(pendingReview, userId3, openid3,
                new cn.yqcard.card.service.HolderService.RealnameCmd("学生", newIdCard(), "13915000003"));

        int handled = studentService.run();

        assertThat(spis.studentRefunded).containsExactly(overdue);
        assertThat(handled).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'job_student_timeout_refund'",
                Integer.class)).isGreaterThanOrEqualTo(1);
    }
}
