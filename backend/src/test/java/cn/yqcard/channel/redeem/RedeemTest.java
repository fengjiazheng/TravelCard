package cn.yqcard.channel.redeem;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.UnexpectedRollbackException;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 持卡人兑换（#19）：校验顺序、6001~6004、必测 #14（重复使用）、5.13 #8（截止日当天有效）、开卡失败回滚。 */
class RedeemTest extends ChannelTestBase {

    private static final String REDEEM = "/api/v1/redeem";

    private long orderId;
    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        long channelId = insertChannel("阳泉市总工会", "李红", "13200010001", 1);
        orderId = insertChannelOrder(channelId, 1, 100, 1, 1, ChannelStatus.ORDER_EXECUTING);
        userToken = userToken("redeem-user");
    }

    private Map<String, Object> body(String code) {
        return Map.of("code", code, "requestId", "req-1");
    }

    @Test
    void requiresUserTokenAndParams() throws Exception {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        assertCode(post(REDEEM, body(code), null), ErrorCode.UNAUTHORIZED);
        assertCode(post(REDEEM, body(code), channelToken(1)), ErrorCode.UNAUTHORIZED);
        assertCode(post(REDEEM, body(code), operatorToken()), ErrorCode.UNAUTHORIZED);
        assertCode(post(REDEEM, Map.of("requestId", "r"), userToken), ErrorCode.PARAM);
        assertCode(post(REDEEM, Map.of("code", code), userToken), ErrorCode.PARAM);
        assertCode(post(REDEEM, Map.of("code", " ", "requestId", "r"), userToken), ErrorCode.PARAM);
        assertThat(((Number) jdbc.queryForMap("SELECT status FROM t_redeem_code WHERE code = ?", code).get("status"))
                .intValue()).isZero();
    }

    @Test
    void rejectsMalformedOrUnknownCodes() throws Exception {
        assertCode(post(REDEEM, body("ABCDEFGHJKMO"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKM0"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKM1"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKMI"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKML"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKM"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ABCDEFGHJKMNPQ"), userToken), ErrorCode.REDEEM_INVALID);
        assertCode(post(REDEEM, body("ZZZZZZZZZZZZ"), userToken), ErrorCode.REDEEM_INVALID);
        assertThat(msg(post(REDEEM, body("ZZZZZZZZZZZZ"), userToken))).isEqualTo(ErrorCode.REDEEM_INVALID.message());
    }

    @Test
    void redeemSuccessOpensPendingCard() throws Exception {
        String code = randomCode();
        long codeId = insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));

        JsonNode card = data(post(REDEEM, body(code), userToken)).get("card");
        assertThat(card.get("status").asInt()).isZero();
        assertThat(card.get("cardNo").asText()).startsWith("YQ");
        assertThat(card.get("expireDate").asText()).isEqualTo(today().plusDays(364).toString());
        assertThat(card.get("realnameDeadline").asText()).isEqualTo(today().plusDays(90).toString());
        long cardId = card.get("cardId").asLong();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, card_id, used_time FROM t_redeem_code WHERE id = ?", codeId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_USED);
        assertThat(((Number) row.get("card_id")).longValue()).isEqualTo(cardId);
        assertThat(row.get("used_time")).isNotNull();
        Map<String, Object> cardRow = jdbc.queryForMap(
                "SELECT channel_order_id, source_type, channel_type, status, start_date, expire_date FROM t_card WHERE id = ?",
                cardId);
        assertThat(((Number) cardRow.get("channel_order_id")).longValue()).isEqualTo(orderId);
        assertThat(((Number) cardRow.get("source_type")).intValue()).isEqualTo(2);
        assertThat(((Number) cardRow.get("channel_type")).intValue()).isEqualTo(1);
        assertThat(((Number) cardRow.get("status")).intValue()).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem' AND target_id = ?",
                String.valueOf(codeId))).isEqualTo(1);
        // 日志 / 审计里不留完整码
        String afterJson = jdbc.queryForObject("SELECT after_json FROM t_audit_log WHERE action = 'redeem'", String.class);
        assertThat(afterJson).doesNotContain(code);
    }

    @Test
    void lowerCaseInputIsAccepted() throws Exception {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        JsonNode ok = post(REDEEM, body(code.toLowerCase()), userToken);
        assertThat(ok.get("code").asInt()).isZero();
    }

    @Test
    void reusedCodeIsRejectedWith6002() throws Exception {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        assertThat(post(REDEEM, body(code), userToken).get("code").asInt()).isZero();
        // 必测 #14：重复使用 → 拒绝，提示「该码已使用」
        JsonNode second = post(REDEEM, body(code), userToken);
        assertCode(second, ErrorCode.REDEEM_USED);
        assertThat(msg(second)).isEqualTo("该码已被使用");
        assertThat(count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ?", orderId)).isEqualTo(1);
    }

    @Test
    void voidedCodeIsRejectedWith6004() throws Exception {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_VOID, endOfDay(tomorrow()));
        JsonNode body = post(REDEEM, body(code), userToken);
        assertCode(body, ErrorCode.REDEEM_VOID);
        assertThat(msg(body)).contains("联系工会经办人");
    }

    @Test
    void expiredCodeIsRejectedWith6003AndVoided() throws Exception {
        String code = randomCode();
        long codeId = insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(yesterday()));
        JsonNode body = post(REDEEM, body(code), userToken);
        assertCode(body, ErrorCode.REDEEM_EXPIRED);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, invalid_time, invalid_reason FROM t_redeem_code WHERE id = ?", codeId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_VOID);
        assertThat(row.get("invalid_time")).isNotNull();
        assertThat(row.get("invalid_reason")).isEqualTo(ChannelStatus.INVALID_REASON_EXPIRED);
        assertThat(count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ?", orderId)).isZero();
    }

    @Test
    void codeExpiringTodayIsStillValid() throws Exception {
        String code = randomCode();
        insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(today()));
        // 5.13 #8：截止日当天 23:59:59 前兑换均有效
        assertThat(post(REDEEM, body(code), userToken).get("code").asInt()).isZero();
        String justExpired = randomCode();
        insertRedeemCode(justExpired, orderId, 1, ChannelStatus.CODE_UNUSED, LocalDateTime.now(Yq.ZONE).minusSeconds(5).withNano(0));
        assertCode(post(REDEEM, body(justExpired), userToken), ErrorCode.REDEEM_EXPIRED);
    }

    @Test
    void cardOpenFailureRollsBackTheClaim() throws Exception {
        // 失败注入只对 JDBC 替身有效；合并后真实 CardSpi 下跳过（真实模块自己测开卡失败的回滚）
        assumeJdbcCardSpiStub();
        String code = randomCode();
        long codeId = inNewTransaction(() -> insertRedeemCode(code, orderId, 1, ChannelStatus.CODE_UNUSED,
                endOfDay(tomorrow())));
        JdbcCardSpi.failNextRedeem(BizException.param("模拟开卡失败"));
        // 独立事务里兑换：服务层抛异常 → 事务回滚 → TransactionTemplate 提交时抛 UnexpectedRollbackException
        assertThatThrownBy(() -> inNewTransaction(() -> post(REDEEM, body(code), userToken)))
                .isInstanceOf(UnexpectedRollbackException.class);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, card_id, used_time FROM t_redeem_code WHERE id = ?", codeId);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(ChannelStatus.CODE_UNUSED);
        assertThat(row.get("card_id")).isNull();
        assertThat(row.get("used_time")).isNull();
        assertThat(inNewTransaction(() -> count("SELECT COUNT(*) FROM t_card WHERE channel_order_id = ?", orderId)))
                .isZero();
        // 回滚后同一个码还能再兑换成功
        assertThat(inNewTransaction(() -> post(REDEEM, body(code), userToken).get("code").asInt())).isZero();
    }
}
