package cn.yqcard.channel.redeem;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 每日 02:30 兑换码到期作废：幂等、只动过期未使用的码、写审计。 */
class RedeemCodeJobTest extends ChannelTestBase {

    @Autowired
    private RedeemCodeService redeemCodeService;
    @Autowired
    private RedeemCodeJobs redeemCodeJobs;

    @Test
    void voidExpiredCodesIsIdempotentAndOnlyTouchesExpiredUnused() {
        long channelId = insertChannel("阳泉市总工会", "李红", "13100010001", 1);
        long orderId = insertChannelOrder(channelId, 1, 20, 1, 1, ChannelStatus.ORDER_EXECUTING);
        for (int i = 0; i < 3; i++) {
            insertRedeemCode(randomCode(), orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(yesterday()));
        }
        long expiredUsed = insertRedeemCode(randomCode(), orderId, 1, ChannelStatus.CODE_USED, endOfDay(yesterday()));
        long notExpired = insertRedeemCode(randomCode(), orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        long expiredToday = insertRedeemCode(randomCode(), orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(today()));

        assertThat(redeemCodeService.voidExpiredCodes()).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM t_redeem_code WHERE status = 2 AND invalid_reason = '超兑换截止'"))
                .isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem_expire' AND operator_type = 3"))
                .isEqualTo(1);
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_redeem_code WHERE id = ?", expiredUsed)
                .get("status")).intValue()).isEqualTo(ChannelStatus.CODE_USED);
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_redeem_code WHERE id = ?", notExpired)
                .get("status")).intValue()).isEqualTo(ChannelStatus.CODE_UNUSED);
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_redeem_code WHERE id = ?", expiredToday)
                .get("status")).intValue()).isEqualTo(ChannelStatus.CODE_UNUSED);
        Map<String, Object> voided = jdbc.queryForMap(
                "SELECT invalid_time FROM t_redeem_code WHERE status = 2 LIMIT 1");
        assertThat(voided.get("invalid_time")).isNotNull();

        // 幂等：再跑一次返回 0
        assertThat(redeemCodeService.voidExpiredCodes()).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem_expire'")).isEqualTo(1);
    }

    @Test
    void jobWrapperRunsTheServiceMethod() {
        long orderId = insertChannelOrder(insertChannel("单位", "张三", "13100010002", 1), 1, 5, 1, 1,
                ChannelStatus.ORDER_EXECUTING);
        insertRedeemCode(randomCode(), orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(yesterday()));
        redeemCodeJobs.run();
        assertThat(count("SELECT COUNT(*) FROM t_redeem_code WHERE status = 2")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'job_failed'")).isZero();
    }
}
