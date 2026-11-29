package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** 持卡人端 · 获取动态码 #14（卡状态拦截表全部错误码；核销域不改 t_card）。 */
class CardCodeTest extends VerifyTestBase {

    /** 建一个持卡人（指定学生证 / 授权 / 删除状态）及其名下一张状态的卡，用本人 token 取码，断言错误码。 */
    private void assertBlocked(String tag, int cardStatus, int verifyStatus, int authStatus, int deleteStatus,
                               ErrorCode expected) throws Exception {
        String openid = VerifyFixtures.userOpenid("code_" + tag);
        long holderId = insertHolder(openid, verifyStatus, authStatus, deleteStatus);
        long cardId = insertCard(uniqueCardNo(), holderId, cardStatus);
        assertCode(get("/api/v1/cards/" + cardId + "/code", userToken("code_" + tag)), expected);
    }

    @Test
    void successReturnsGroupedCodeAndHolderInfo() throws Exception {
        VerifyFixtures.awaitFreshSlice(paramService.getInt("code.ttl_seconds"));
        String openid = VerifyFixtures.userOpenid("code_ok");
        long holderId = insertHolder(openid);
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);

        JsonNode data = data(get("/api/v1/cards/" + cardId + "/code", userToken("code_ok")));
        assertThat(data.get("cardNo").asText()).isEqualTo(cardNo);
        assertThat(data.get("dynamicCode").asText()).matches("^[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}$");
        assertThat(data.get("dynamicCode").asText()).isEqualTo(dynamicCode(cardNo, 0));
        long now = Yq.epochSecond();
        assertThat(data.get("expireAt").asLong()).isGreaterThan(now);
        assertThat(data.get("expireAt").asLong()).isLessThanOrEqualTo(now + paramService.getInt("code.ttl_seconds"));
        assertThat(data.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(data.get("holderName").asText()).isEqualTo("张 *");
        assertThat(data.get("cardNoTail").asText()).isEqualTo(cardNo.substring(8));
        assertThat(data.get("expireDate").asText()).isEqualTo(Yq.today().plusDays(300).toString());
        assertThat(data.get("status").asInt()).isEqualTo(1);
        assertThat(data.get("statusName").asText()).isEqualTo("有效");
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Price");
    }

    @Test
    void notOwnerAndMissingCard() throws Exception {
        long holderId = insertHolder(VerifyFixtures.userOpenid("code_owner"));
        long cardId = insertCard(uniqueCardNo(), holderId, 1);
        // 已实名的卡按持卡人 openid 判断归属
        assertCode(get("/api/v1/cards/" + cardId + "/code", userToken("someone-else")), ErrorCode.FORBIDDEN);
        assertCode(get("/api/v1/cards/" + cardId + "/code", newTicketToken(1L)), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/cards/999999/code", userToken("someone-else")), ErrorCode.CARD_NOT_FOUND);
    }

    @Test
    void cardStatusBlocksCode() throws Exception {
        // 0 待实名 → 3004（造一张有持卡人但 status=0 的卡；真实未实名的卡没有持卡人，会先在归属判断处返回 2002）
        long holderId = insertHolder(VerifyFixtures.userOpenid("code_s0"));
        long cardId = insertCard(uniqueCardNo(), holderId, 0);
        assertCode(get("/api/v1/cards/" + cardId + "/code", userToken("code_s0")), ErrorCode.CARD_NOT_REALNAME);

        // 5 审核中 + 学生证待审 → 3011；+ 已驳回 → 4003
        assertBlocked("pend", 5, 0, 1, 0, ErrorCode.STUDENT_PENDING);
        assertBlocked("rej", 5, 2, 1, 0, ErrorCode.STUDENT_REJECTED);
        // 3 已冻结 → 3002；4 已退款 → 3013；6 已作废 → 3012
        assertBlocked("frozen", 3, 1, 1, 0, ErrorCode.CARD_FROZEN);
        assertBlocked("refunded", 4, 1, 1, 0, ErrorCode.CARD_REFUNDED);
        assertBlocked("void", 6, 1, 1, 0, ErrorCode.CARD_VOID);
    }

    @Test
    void privacyStatesSuspendCard() throws Exception {
        // 授权撤回 → 3014；删除申请中 → 3014；已删除 → 3014
        assertBlocked("revoked", 1, 1, 0, 0, ErrorCode.CARD_SUSPENDED);
        assertBlocked("deleting", 1, 1, 1, 1, ErrorCode.CARD_SUSPENDED);
        assertBlocked("deleted", 1, 1, 1, 2, ErrorCode.CARD_SUSPENDED);
    }

    @Test
    void expiredCardReturns3003WithoutTouchingCard() throws Exception {
        long holderId = insertHolder(VerifyFixtures.userOpenid("code_expired"));
        String token = userToken("code_expired");
        LocalDate expire = Yq.today().minusDays(2);
        long cardId = insertCard(uniqueCardNo(), holderId, 1, expire.minusDays(10), expire);

        JsonNode res = get("/api/v1/cards/" + cardId + "/code", token);
        assertCode(res, ErrorCode.CARD_EXPIRED);
        assertThat(msg(res)).isEqualTo("该卡已过有效期（" + expire + "）");
        // 核销域不写 t_card：状态仍是「有效」，置过期由 card 模块负责
        assertThat(jdbc.queryForObject("SELECT status FROM t_card WHERE id = ?", Integer.class, cardId)).isEqualTo(1);

        // 已过期状态的卡同样被拦
        long expiredStatus = insertCard(uniqueCardNo(), holderId, 2, expire.minusDays(10), expire);
        assertCode(get("/api/v1/cards/" + expiredStatus + "/code", token), ErrorCode.CARD_EXPIRED);

        // 到期日 = 今天：仍可出示
        LocalDate today = Yq.today();
        long lastDay = insertCard(uniqueCardNo(), holderId, 1, today.minusDays(10), today);
        assertThat(code(get("/api/v1/cards/" + lastDay + "/code", token))).isZero();
    }

    @Test
    void requiresUserToken() throws Exception {
        long holderId = insertHolder(VerifyFixtures.userOpenid("code_token"));
        long cardId = insertCard(uniqueCardNo(), holderId, 1);
        assertCode(get("/api/v1/cards/" + cardId + "/code", null), ErrorCode.UNAUTHORIZED);
        // 核销端 / 后台 token 不是持卡人登录态
        assertCode(get("/api/v1/cards/" + cardId + "/code", newTicketToken(1L)), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/cards/" + cardId + "/code", operatorToken()), ErrorCode.UNAUTHORIZED);
    }
}
