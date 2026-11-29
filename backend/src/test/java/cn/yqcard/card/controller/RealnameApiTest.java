package cn.yqcard.card.controller;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.platform.sms.SmsService;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** #10 实名接口（文档 9.3 用例 1、2、5）：协议勾选、正常实名、一证超限、格式错误、验证码、归属、登录态。 */
class RealnameApiTest extends TradeCardTestBase {
    @Autowired
    SmsService smsService;

    private static Map<String, Object> body(String name, String id, String mobile, Boolean auth, Boolean agreement,
                                            String smsCode) {
        Map<String, Object> m = new HashMap<>();
        m.put("realName", name);
        m.put("idCardNo", id);
        m.put("mobile", mobile);
        m.put("authAgreed", auth);
        m.put("agreementAgreed", agreement);
        m.put("requestId", "rn-" + tag());
        if (smsCode != null) {
            m.put("smsCode", smsCode);
        }
        return m;
    }

    @Test
    void realnameActivatesCard() throws Exception {
        String user = "rn-ok-" + tag();
        String token = userToken(user);
        long cardId = newPendingCard(userId(user), CardStatus.CHANNEL_CITIZEN);
        String today = cn.yqcard.common.Yq.today().toString();

        JsonNode d = data(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "13901000001", true, true, null), token));
        assertThat(d.get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
        assertThat(d.get("statusName").asText()).isEqualTo("有效");
        assertThat(d.get("startDate").asText()).isEqualTo(today);
        assertThat(d.get("expireDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(364).toString());
        assertThat(d.get("needStudentVerify").asBoolean()).isFalse();
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(cardId).getActivateTime()).isNotNull();
    }

    @Test
    void agreementsAndRequestAreRequired() throws Exception {
        String user = "rn-agree-" + tag();
        String token = userToken(user);
        long cardId = newPendingCard(userId(user), CardStatus.CHANNEL_CITIZEN);
        JsonNode noAuth = post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "13901000002", false, true, null), token);
        assertCode(noAuth, ErrorCode.PARAM);
        assertThat(msg(noAuth)).isEqualTo("请先阅读并同意相关协议");
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "13901000002", true, null, null), token), ErrorCode.PARAM);
        Map<String, Object> noReq = body("张三", ID_CARDS[0], "13901000002", true, true, null);
        noReq.remove("requestId");
        assertThat(msg(post("/api/v1/cards/" + cardId + "/realname", noReq, token))).contains("requestId");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
    }

    @Test
    void thirdCardForSameIdIsRejected() throws Exception {
        String user = "rn-limit-" + tag();
        String token = userToken(user);
        long userId = userId(user);
        String id = ID_CARDS[5];
        newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "李四", id, "13901000011");
        newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "李四", id, "13901000012");
        long third = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        assertCode(post("/api/v1/cards/" + third + "/realname",
                body("李四", id, "13901000013", true, true, null), token), ErrorCode.REALNAME_LIMIT);
    }

    @Test
    void formatErrorsAndSmsCode() throws Exception {
        String user = "rn-fmt-" + tag();
        String token = userToken(user);
        long cardId = newPendingCard(userId(user), CardStatus.CHANNEL_CITIZEN);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张", ID_CARDS[0], "13901000021", true, true, null), token), ErrorCode.ID_FORMAT);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", "140303199001010011", "13901000021", true, true, null), token), ErrorCode.ID_FORMAT);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "1390100002", true, true, null), token), ErrorCode.PARAM);
        // 短信验证码：先给这个手机号发一条，再传错的验证码 → 2003
        smsService.issue("realname", "13901000022", null);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "13901000022", true, true, "000000"), token), ErrorCode.SMS_CODE_INVALID);
        // 正确的验证码 → 成功
        JsonNode d = data(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[0], "13901000022", true, true, "123456"), token));
        assertThat(d.get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
    }

    @Test
    void ownershipAndLogin() throws Exception {
        String owner = "rn-owner-" + tag();
        String other = "rn-other-" + tag();
        String otherToken = userToken(other);
        long cardId = newPendingCard(userId(owner), CardStatus.CHANNEL_CITIZEN);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[6], "13901000031", true, true, null), otherToken), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[6], "13901000031", true, true, null), null), ErrorCode.UNAUTHORIZED);
        // 已退款的卡 → 3013；已作废 → 3012
        jdbc.update("UPDATE t_card SET status = 4 WHERE id = ?", cardId);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[6], "13901000031", true, true, null), userToken(owner)), ErrorCode.CARD_REFUNDED);
        jdbc.update("UPDATE t_card SET status = 6 WHERE id = ?", cardId);
        assertCode(post("/api/v1/cards/" + cardId + "/realname",
                body("张三", ID_CARDS[6], "13901000031", true, true, null), userToken(owner)), ErrorCode.CARD_VOID);
    }

    @Test
    void studentCardGoesVerifyingThenUploadImages() throws Exception {
        String user = "rn-stu-" + tag();
        String token = userToken(user);
        long cardId = newPendingCard(userId(user), CardStatus.CHANNEL_STUDENT);
        JsonNode d = data(post("/api/v1/cards/" + cardId + "/realname",
                body("学生", ID_CARDS[7], "13901000041", true, true, null), token));
        assertThat(d.get("status").asInt()).isEqualTo(CardStatus.VERIFYING);
        assertThat(d.get("statusName").asText()).isEqualTo("审核中");
        assertThat(d.get("needStudentVerify").asBoolean()).isTrue();
        assertThat(d.has("startDate")).isFalse();

        JsonNode upload = data(post("/api/v1/cards/" + cardId + "/student-verify",
                Map.of("imageUrls", java.util.List.of("/files/s1.jpg")), token));
        assertThat(upload.get("verifyStatus").asInt()).isZero();
        assertThat(upload.get("cardStatus").asInt()).isEqualTo(CardStatus.VERIFYING);
        assertThat(jdbc.queryForObject("SELECT verify_img FROM t_card_holder WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)",
                String.class, cardId)).isEqualTo("/files/s1.jpg");
        // 重新上传覆盖；超过 2 张 → 1001
        data(post("/api/v1/cards/" + cardId + "/student-verify",
                Map.of("imageUrls", java.util.List.of("/files/s2.jpg", "/files/s3.jpg")), token));
        assertCode(post("/api/v1/cards/" + cardId + "/student-verify",
                Map.of("imageUrls", java.util.List.of("a", "b", "c")), token), ErrorCode.PARAM);
        assertCode(post("/api/v1/cards/" + cardId + "/student-verify", Map.of("imageUrls", java.util.List.of()), token),
                ErrorCode.PARAM);
        assertThat(jdbc.queryForObject("SELECT verify_img FROM t_card_holder WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)",
                String.class, cardId)).isEqualTo("/files/s2.jpg,/files/s3.jpg");
    }

    @Test
    void studentVerifyRejectsNonStudentCardAndAnonymous() throws Exception {
        String user = "rn-stu-2-" + tag();
        String token = userToken(user);
        long citizen = newActiveCard(userId(user), CardStatus.CHANNEL_CITIZEN, "市民", ID_CARDS[8], "13901000051");
        assertCode(post("/api/v1/cards/" + citizen + "/student-verify", Map.of("imageUrls", java.util.List.of("a")), token),
                ErrorCode.PARAM);
        long pending = newPendingCard(userId(user), CardStatus.CHANNEL_STUDENT);
        assertCode(post("/api/v1/cards/" + pending + "/student-verify", Map.of("imageUrls", java.util.List.of("a")), token),
                ErrorCode.PARAM);
        assertCode(post("/api/v1/cards/" + citizen + "/student-verify", Map.of("imageUrls", java.util.List.of("a")), null),
                ErrorCode.UNAUTHORIZED);
    }
}
