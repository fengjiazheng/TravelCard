package cn.yqcard.card.privacy;

import cn.yqcard.card.CardStatus;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #20 个人信息、#21 撤回授权、#22 申请删除（含发码入口）：脱敏、无明文、2003、核销暂停标记。U15。 */
class HolderPrivacyApiTest extends TradeCardTestBase {

    private record Session(String token, long userId, long cardId) {
    }

    private Session realnamed(String name, String id, String mobile) throws Exception {
        String token = userToken(name);
        long userId = userId(name);
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "张三丰", id, mobile);
        return new Session(token, userId, cardId);
    }

    @Test
    void viewIsMasked() throws Exception {
        Session s = realnamed("pv-view-" + tag(), ID_CARDS[0], "13903000001");
        JsonNode d = data(get("/api/v1/holder/privacy", s.token()));
        assertThat(d.get("realNameMask").asText()).isEqualTo("张 *");
        assertThat(d.get("idCardMask").asText()).isEqualTo("1101 ********** 002X");
        assertThat(d.get("mobileMask").asText()).isEqualTo("139 **** 0001");
        assertThat(d.get("holderType").asInt()).isEqualTo(1);
        assertThat(d.get("authStatus").asInt()).isEqualTo(1);
        assertThat(d.get("authTime").asText()).isNotBlank();
        assertThat(d.get("deleteStatus").asInt()).isZero();
        assertThat(d.get("agreementTime").asText()).isEqualTo(d.get("authTime").asText());
        String body = d.toString();
        assertThat(body).doesNotContain("张三丰").doesNotContain(ID_CARDS[0]).doesNotContain("13903000001");
    }

    @Test
    void viewWithoutRealnameIsEmpty() throws Exception {
        String token = userToken("pv-empty-" + tag());
        JsonNode d = data(get("/api/v1/holder/privacy", token));
        assertThat(d.isNull()).isFalse();
        assertThat(d.isEmpty()).isTrue();
        assertCode(get("/api/v1/holder/privacy", null), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void revokeSuspendsVerification() throws Exception {
        Session s = realnamed("pv-revoke-" + tag(), ID_CARDS[1], "13903000002");
        JsonNode d = data(post("/api/v1/holder/privacy/revoke", Map.of("requestId", "rk-" + tag()), s.token()));
        assertThat(d.get("authStatus").asInt()).isZero();
        CardBrief brief = cardSpi.findById(s.cardId()).orElseThrow();
        assertThat(brief.holderAuthStatus()).isEqualTo(CardStatus.AUTH_REVOKED);
        assertThat(brief.status()).isEqualTo(CardStatus.ACTIVE); // 卡状态不变
        JsonNode detail = data(get("/api/v1/cards/" + s.cardId(), s.token()));
        assertThat(detail.get("authSuspended").asBoolean()).isTrue();
        JsonNode view = data(get("/api/v1/holder/privacy", s.token()));
        assertThat(view.get("authStatus").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'privacy_revoke'", Integer.class))
                .isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT before_json FROM t_audit_log WHERE action = 'privacy_revoke' LIMIT 1",
                Object.class)).isNull();
        // 重新实名会重新授权（这里只验证撤回后再次撤回也是幂等的）
        assertThat(data(post("/api/v1/holder/privacy/revoke", Map.of("requestId", "rk-" + tag()), s.token()))
                .get("authStatus").asInt()).isZero();
    }

    @Test
    void revokeRequiresRealnameAndRequestId() throws Exception {
        String token = userToken("pv-nore-" + tag());
        assertThat(msg(post("/api/v1/holder/privacy/revoke", Map.of("requestId", "x"), token)))
                .isEqualTo("请先完成实名认证");
        Session s = realnamed("pv-req-" + tag(), ID_CARDS[2], "13903000003");
        assertThat(msg(post("/api/v1/holder/privacy/revoke", Map.of(), s.token()))).contains("requestId");
        assertThat(cardSpi.findById(s.cardId()).orElseThrow().holderAuthStatus()).isEqualTo(1);
    }

    @Test
    void deleteApplyNeedsSmsCode() throws Exception {
        Session s = realnamed("pv-del-" + tag(), ID_CARDS[3], "13903000004");
        assertCode(post("/api/v1/holder/privacy/sms", Map.of(), s.token()), ErrorCode.PARAM);
        JsonNode sms = data(post("/api/v1/holder/privacy/sms", Map.of("requestId", "sms-" + tag()), s.token()));
        assertThat(sms.get("expiresIn").asInt()).isEqualTo(300);
        // 错验证码 → 2003；缺字段 → 1001
        assertCode(post("/api/v1/holder/privacy/delete-apply", Map.of("smsCode", "000000", "requestId", "d"), s.token()),
                ErrorCode.SMS_CODE_INVALID);
        assertThat(msg(post("/api/v1/holder/privacy/delete-apply", Map.of("requestId", "d"), s.token()))).contains("验证码");
        assertThat(msg(post("/api/v1/holder/privacy/delete-apply", Map.of("smsCode", "123456"), s.token()))).contains("requestId");
        JsonNode d = data(post("/api/v1/holder/privacy/delete-apply",
                Map.of("smsCode", "123456", "requestId", "del-" + tag()), s.token()));
        assertThat(d.get("deleteStatus").asInt()).isEqualTo(1);
        CardBrief brief = cardSpi.findById(s.cardId()).orElseThrow();
        assertThat(brief.holderDeleteStatus()).isEqualTo(1);
        assertThat(data(get("/api/v1/cards/" + s.cardId(), s.token())).get("authSuspended").asBoolean()).isTrue();
        assertThat(data(get("/api/v1/holder/privacy", s.token())).get("deleteStatus").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'privacy_delete_apply'", Integer.class))
                .isGreaterThanOrEqualTo(1);
        // 验证码一次性：再用同一个码 → 2003
        assertCode(post("/api/v1/holder/privacy/delete-apply",
                Map.of("smsCode", "123456", "requestId", "del2-" + tag()), s.token()), ErrorCode.SMS_CODE_INVALID);
    }

    @Test
    void smsRequiresRealname() throws Exception {
        String token = userToken("pv-nosms-" + tag());
        assertThat(msg(post("/api/v1/holder/privacy/sms", Map.of("requestId", "x"), token)))
                .isEqualTo("请先完成实名认证");
        assertCode(post("/api/v1/holder/privacy/sms", Map.of("requestId", "x"), null), ErrorCode.UNAUTHORIZED);
    }
}
