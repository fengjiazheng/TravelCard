package cn.yqcard.channel;

import cn.yqcard.channel.registry.ChannelService;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link ChannelSpiImpl}：card 模块定时任务依赖的两个方法（必测 #15 的工会侧）。 */
class ChannelSpiImplTest extends ChannelTestBase {

    @Autowired
    private ChannelSpi channelSpi;
    @Autowired
    private ChannelService channelService;

    @Test
    void findChannelReturnsBriefWithoutPlaintextMobile() {
        long id = insertChannel("阳泉市总工会", "李红", "13700010001", 1);
        Optional<ChannelBrief> brief = channelSpi.findChannel(id);
        assertThat(brief).isPresent();
        assertThat(brief.get().id()).isEqualTo(id);
        assertThat(brief.get().channelName()).isEqualTo("阳泉市总工会");
        assertThat(brief.get().unitType()).isEqualTo(1);
        assertThat(brief.get().contactName()).isEqualTo("李红");
        assertThat(brief.get().contactMobileMask()).isEqualTo("137 **** 0001");
        assertThat(brief.get().status()).isEqualTo(1);
        assertThat(brief.get().inviteCode()).startsWith("T");

        assertThat(channelSpi.findChannel(id + 1000)).isEmpty();
        assertThat(channelSpi.findChannel(id).orElseThrow().toString()).doesNotContain("13700010001");
    }

    @Test
    void voidRedeemCodeByCardMarksUsedCodeAsVoidIdempotently() {
        long orderId = insertChannelOrder(insertChannel("单位", "张三", "13700020001", 1), 1, 10, 1, 1, 2);
        long codeId = insertRedeemCode(randomCode(), orderId, 1, 1, endOfDay(tomorrow()));
        jdbc.update("UPDATE t_redeem_code SET card_id = 7788 WHERE id = ?", codeId);

        channelSpi.voidRedeemCodeByCard(7788L, "领取后 90 天未实名");

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, invalid_time, invalid_reason FROM t_redeem_code WHERE id = ?", codeId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_VOID);
        assertThat(row.get("invalid_time")).isNotNull();
        assertThat(row.get("invalid_reason")).isEqualTo("领取后 90 天未实名");
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem_void_by_card' AND target_id = ?",
                String.valueOf(codeId))).isEqualTo(1);

        // 幂等：重复调用不报错、不改原因
        channelSpi.voidRedeemCodeByCard(7788L, "another reason");
        row = jdbc.queryForMap("SELECT status, invalid_reason FROM t_redeem_code WHERE id = ?", codeId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_VOID);
        assertThat(row.get("invalid_reason")).isEqualTo("领取后 90 天未实名");

        // 未知卡、未使用的码：都不抛异常也不动数据
        channelSpi.voidRedeemCodeByCard(999999L, "x");
        long unused = insertRedeemCode(randomCode(), orderId, 1, 0, endOfDay(tomorrow()));
        jdbc.update("UPDATE t_redeem_code SET card_id = 7799 WHERE id = ?", unused);
        channelSpi.voidRedeemCodeByCard(7799L, "x");
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_redeem_code WHERE id = ?", unused)
                .get("status")).intValue()).isZero();
    }

    @Test
    void voidRedeemCodeTruncatesLongReasonAndDefaultsBlank() {
        long orderId = insertChannelOrder(insertChannel("单位", "张三", "13700030001", 1), 1, 10, 1, 1, 2);
        long longId = insertRedeemCode(randomCode(), orderId, 1, 1, endOfDay(tomorrow()));
        jdbc.update("UPDATE t_redeem_code SET card_id = 8001 WHERE id = ?", longId);
        String longReason = "因".repeat(150);
        channelSpi.voidRedeemCodeByCard(8001L, longReason);
        assertThat((String) jdbc.queryForMap("SELECT invalid_reason FROM t_redeem_code WHERE id = ?", longId)
                .get("invalid_reason")).hasSize(100);

        long blankId = insertRedeemCode(randomCode(), orderId, 1, 1, endOfDay(tomorrow()));
        jdbc.update("UPDATE t_redeem_code SET card_id = 8002 WHERE id = ?", blankId);
        channelSpi.voidRedeemCodeByCard(8002L, "  ");
        assertThat((String) jdbc.queryForMap("SELECT invalid_reason FROM t_redeem_code WHERE id = ?", blankId)
                .get("invalid_reason")).isEqualTo(ChannelStatus.INVALID_REASON_UNREALNAME);
    }
}
