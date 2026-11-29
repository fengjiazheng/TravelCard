package cn.yqcard.card.controller;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户端发短信验证码（脚手架补充接口 POST /api/v1/sms/send）：U4 实名页与 U15 注销申请的发码入口。
 * 文档 7.2.1 没有定义它，这里钉住与小程序 {@code api/holder.js sendSmsCode(mobile, scene)} 的契约。
 *
 * <p>下单、支付、发码、实名都会真实提交（基类的 {@code buyAndPay} 每步各开一个独立事务；支付事件在提交后才触发开卡），
 * 不要把它们套进同一个外层事务——事件监听器的独立事务会和外层持有的订单行锁互等。已提交的数据由类级清理器统一清掉。
 */
class HolderSmsApiTest extends TradeCardTestBase {

    private static String mobile() {
        return "139" + String.format("%08d", Math.abs(System.nanoTime() % 100_000_000L));
    }

    private static String rid() {
        return UUID.randomUUID().toString();
    }

    @Test
    void realnameSceneSendsCodeThatTheRealnameEndpointAccepts() throws Exception {
        String user = "sms-real-" + tag();
        String mobile = mobile();
        String orderNo = buyAndPay(user, 1, 1);
        // 登录放在 buyAndPay 之后：用户行已提交；登录本身写 t_user，所以也放进独立提交事务
        String token = inNewTransaction(() -> userToken(user));
        long cardId = data(get("/api/v1/orders/" + orderNo, token)).get("cards").get(0).get("cardId").asLong();

        JsonNode sent = data(post("/api/v1/sms/send",
                Map.of("mobile", mobile, "scene", "realname", "requestId", rid()), token));
        assertThat(sent.get("expiresIn").asInt()).isEqualTo(300);

        // 发出去的验证码（mock 固定 123456）能被 #10 实名接口接受；错误验证码 2003
        JsonNode wrong = post("/api/v1/cards/" + cardId + "/realname", Map.of(
                "realName", "李四", "idCardNo", newIdCard(), "mobile", mobile,
                "smsCode", "000000", "authAgreed", true, "agreementAgreed", true,
                "requestId", rid()), token);
        assertCode(wrong, ErrorCode.SMS_CODE_INVALID);
        JsonNode ok = post("/api/v1/cards/" + cardId + "/realname", Map.of(
                "realName", "李四", "idCardNo", newIdCard(), "mobile", mobile,
                "smsCode", "123456", "authAgreed", true, "agreementAgreed", true,
                "requestId", rid()), token);
        assertThat(data(ok).get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
    }

    @Test
    void validatesSceneTokenAndRateLimit() throws Exception {
        // 登录与发码都写库：放在同一个独立提交事务里，避免测试事务持锁
        inNewTransaction(() -> {
            String token = userToken("sms-valid-" + tag());
            String mobile = mobile();
            String requestId = rid();

            assertCode(post("/api/v1/sms/send", Map.of("mobile", mobile, "scene", "realname", "requestId", requestId), null),
                    ErrorCode.UNAUTHORIZED);
            assertCode(post("/api/v1/sms/send", Map.of("mobile", mobile, "scene", "login", "requestId", requestId), token),
                    ErrorCode.PARAM);
            assertCode(post("/api/v1/sms/send", Map.of("mobile", mobile, "scene", "realname"), token), ErrorCode.PARAM);
            assertCode(post("/api/v1/sms/send", Map.of("scene", "realname", "requestId", requestId), token), ErrorCode.PARAM);
            assertCode(post("/api/v1/sms/send", Map.of("mobile", "123", "scene", "realname", "requestId", requestId), token),
                    ErrorCode.PARAM);

            // 同一手机号同场景 1 次 / 分钟
            data(post("/api/v1/sms/send", Map.of("mobile", mobile, "scene", "realname", "requestId", requestId), token));
            JsonNode again = post("/api/v1/sms/send",
                    Map.of("mobile", mobile, "scene", "realname", "requestId", rid()), token);
            assertThat(code(again)).isEqualTo(ErrorCode.PARAM.code());
            assertThat(msg(again)).contains("频繁");
            return null;
        });
    }

    /** 注销场景不传手机号：没有实名行时 1001；有实名行时发给实名行手机号。 */
    @Test
    void privacyDeleteSceneFallsBackToRealnameMobile() throws Exception {
        String user = "sms-del-" + tag();
        String token = inNewTransaction(() -> userToken(user));

        JsonNode none = post("/api/v1/sms/send",
                Map.of("scene", "privacy_delete", "requestId", rid()), token);
        assertThat(code(none)).isEqualTo(ErrorCode.PARAM.code());
        assertThat(msg(none)).contains("实名");

        String mobile = mobile();
        String orderNo = buyAndPay(user, 1, 1);
        long cardId = data(get("/api/v1/orders/" + orderNo, token)).get("cards").get(0).get("cardId").asLong();
        inNewTransaction(() -> {
            data(post("/api/v1/cards/" + cardId + "/realname", Map.of(
                    "realName", "王五", "idCardNo", newIdCard(), "mobile", mobile,
                    "authAgreed", true, "agreementAgreed", true, "requestId", rid()), token));
            JsonNode sent = post("/api/v1/sms/send",
                    Map.of("scene", "privacy_delete", "requestId", rid()), token);
            assertThat(data(sent).get("expiresIn").asInt()).isEqualTo(300);
            return null;
        });
    }
}
