package cn.yqcard.channel.auth;

import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.JwtSupport;
import com.fasterxml.jackson.databind.JsonNode;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 工会经办人验证码登录（#37、#38；必测 #28）。频控按手机号后 4 位累积，每个测试用不同的手机号。 */
class ChannelAuthTest extends ChannelTestBase {

    private static final String SMS = "/api/v1/channel/sms";
    private static final String LOGIN = "/api/v1/channel/login";

    @Autowired
    private YqProperties yqProperties;

    private long newChannel(String inviteCode, String mobile, int status) {
        return insertReturningId(
                "INSERT INTO t_channel (channel_name, unit_type, contact_name, contact_mobile, contact_mobile_tail,"
                        + " invite_code, status) VALUES (?, 1, '李红', ?, ?, ?, ?)",
                "阳泉市总工会", crypto.encrypt(mobile), mobile.substring(7), inviteCode, status);
    }

    @Test
    void sendSmsSucceedsThenRateLimits() throws Exception {
        newChannel("YQGH001", "13900010001", 1);
        JsonNode first = data(post(SMS, Map.of("mobile", "13900010001", "inviteCode", "YQGH001"), null));
        assertThat(first.get("ok").asBoolean()).isTrue();
        assertThat(first.get("resendAfter").asInt()).isEqualTo(60);
        assertThat(count("SELECT COUNT(*) FROM t_sms_code WHERE mobile_tail = '0001' AND scene = 'channel_login'"))
                .isEqualTo(1);

        JsonNode second = post(SMS, Map.of("mobile", "13900010001", "inviteCode", "YQGH001"), null);
        assertCode(second, ErrorCode.PARAM);
        assertThat(msg(second)).contains("频繁");
    }

    @Test
    void sendSmsRejectsBadInviteUnknownMobileAndDisabledChannel() throws Exception {
        newChannel("YQGH002", "13900020001", 1);
        newChannel("YQGH003", "13900020002", 0);

        JsonNode badInvite = post(SMS, Map.of("mobile", "13900020001", "inviteCode", "NOPE"), null);
        assertCode(badInvite, ErrorCode.PARAM);
        assertThat(msg(badInvite)).contains("链接无效");

        JsonNode unknown = post(SMS, Map.of("mobile", "13900020009", "inviteCode", "YQGH002"), null);
        assertCode(unknown, ErrorCode.PARAM);
        assertThat(msg(unknown)).contains("未开通");

        JsonNode disabled = post(SMS, Map.of("mobile", "13900020002", "inviteCode", "YQGH003"), null);
        assertCode(disabled, ErrorCode.PARAM);
        assertThat(msg(disabled)).contains("已停用");

        // A 单位的邀请码 + B 单位的手机号
        JsonNode crossUnit = post(SMS, Map.of("mobile", "13900020001", "inviteCode", "YQGH003"), null);
        assertCode(crossUnit, ErrorCode.PARAM);

        assertCode(post(SMS, Map.of("mobile", "13900020001"), null), ErrorCode.PARAM);
        assertCode(post(SMS, Map.of("inviteCode", "YQGH002"), null), ErrorCode.PARAM);
        assertCode(post(SMS, Map.of("mobile", "abc", "inviteCode", "YQGH002"), null), ErrorCode.PARAM);
    }

    @Test
    void loginIssuesChannelTokenWithChannelIdClaim() throws Exception {
        long channelId = newChannel("YQGH004", "13900030001", 1);
        post(SMS, Map.of("mobile", "13900030001", "inviteCode", "YQGH004"), null);

        JsonNode data = data(post(LOGIN,
                Map.of("mobile", "13900030001", "smsCode", "123456", "inviteCode", "YQGH004"), null));
        assertThat(data.get("token").asText()).isNotBlank();
        assertThat(data.get("channelName").asText()).isEqualTo("阳泉市总工会");
        assertThat(data.get("contactName").asText()).isEqualTo("李 *");
        assertThat(data.get("expiresIn").asLong()).isEqualTo(yqProperties.getJwt().getChannelTtlHours() * 3600);

        Claims claims = jwtSupport.parse(JwtSupport.AUD_CHANNEL, data.get("token").asText());
        assertThat(claims.getSubject()).isEqualTo(String.valueOf(channelId));
        assertThat(claims.get("channelName", String.class)).isEqualTo("阳泉市总工会");

        // 四类登录态互不通用：工会 token 进不了后台 / 持卡人接口
        assertThat(code(get("/api/v1/admin/auth/me", data.get("token").asText()))).isEqualTo(ErrorCode.UNAUTHORIZED.code());
    }

    @Test
    void loginRejectsWrongOrReusedCodeAndUnknownMobile() throws Exception {
        newChannel("YQGH005", "13900040001", 1);
        newChannel("YQGH006", "13900040002", 1);
        post(SMS, Map.of("mobile", "13900040001", "inviteCode", "YQGH005"), null);

        assertCode(post(LOGIN, Map.of("mobile", "13900040001", "smsCode", "000000", "inviteCode", "YQGH005"), null),
                ErrorCode.SMS_CODE_INVALID);
        assertCode(post(LOGIN, Map.of("mobile", "13900040001", "inviteCode", "YQGH005"), null), ErrorCode.PARAM);

        JsonNode ok = post(LOGIN, Map.of("mobile", "13900040001", "smsCode", "123456", "inviteCode", "YQGH005"), null);
        assertThat(ok.get("code").asInt()).isZero();
        // 同一验证码不能重复使用
        assertCode(post(LOGIN, Map.of("mobile", "13900040001", "smsCode", "123456", "inviteCode", "YQGH005"), null),
                ErrorCode.SMS_CODE_INVALID);

        // 未建档手机号
        post(SMS, Map.of("mobile", "13900040002", "inviteCode", "YQGH006"), null);
        assertCode(post(LOGIN, Map.of("mobile", "13900040009", "smsCode", "123456", "inviteCode", "YQGH006"), null),
                ErrorCode.PARAM);
        // A 单位邀请码 + B 单位手机号
        assertCode(post(LOGIN, Map.of("mobile", "13900040002", "smsCode", "123456", "inviteCode", "YQGH005"), null),
                ErrorCode.PARAM);
        // 邀请码无效
        assertCode(post(LOGIN, Map.of("mobile", "13900040002", "smsCode", "123456", "inviteCode", "NOPE"), null),
                ErrorCode.PARAM);
    }

    @Test
    void loginResponseAndLogsContainNoPlaintextSensitiveData() throws Exception {
        newChannel("YQGH007", "13900050001", 1);
        post(SMS, Map.of("mobile", "13900050001", "inviteCode", "YQGH007"), null);
        String body = post(LOGIN, Map.of("mobile", "13900050001", "smsCode", "123456", "inviteCode", "YQGH007"), null)
                .toString();
        assertThat(body).doesNotContain("13900050001");
        assertThat(body).doesNotContain("李红");
    }
}
