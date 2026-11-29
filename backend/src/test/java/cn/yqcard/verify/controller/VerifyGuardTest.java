package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 核销端守卫（文档 4.2 V1、9.3 用例 #27）：未改初始密码的 token 只放行改密接口（2004）；停用 / 景区停用 2002。 */
class VerifyGuardTest extends VerifyTestBase {

    @BeforeEach
    void burnLowIds() {
        VerifyFixtures.burnLowAccountIds(jdbc);
    }

    /** 建未改密账号并登录，返回 [accountId, initialPassword, token]。 */
    private Object[] newUnchangedAccount(long merchantId) throws Exception {
        String account = uniqueAccount();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("account", account);
        body.put("realName", "守卫员");
        body.put("merchantId", merchantId);
        body.put("role", 1);
        JsonNode created = data(post("/api/v1/admin/verify-accounts", body, operatorToken()));
        String initialPassword = created.get("initialPassword").asText();
        String token = data(post("/api/v1/verify/login", Map.of("account", account, "password", initialPassword), null))
                .get("token").asText();
        return new Object[]{created.get("id").asLong(), initialPassword, token};
    }

    private JsonNode relogin(long accountId, String password) throws Exception {
        return post("/api/v1/verify/login", Map.of("account", accountOf(accountId), "password", password), null);
    }

    @Test
    void unchangedPasswordOnlyReachesPasswordEndpoint() throws Exception {
        Object[] acc = newUnchangedAccount(1L);
        String token = (String) acc[2];
        String cardNo = uniqueCardNo();
        insertCard(cardNo, insertHolder("mock_guard"), 1);

        for (JsonNode res : new JsonNode[]{
                get("/api/v1/verify/card/by-no?cardNo=" + cardNo, token),
                get("/api/v1/verify/card?cardNo=" + cardNo + "&dynamicCode=ABCDEFG23456", token),
                post("/api/v1/verify", Map.of("cardNo", cardNo, "requestId", uuid(), "verifyType", 2), token)}) {
            assertCode(res, ErrorCode.MUST_CHANGE_PWD);
            assertThat(msg(res)).isEqualTo("请先修改初始密码");
        }
        // 什么都没写进去
        assertThat(verifyRecordMapper.selectCount(null)).isZero();
        // 改密接口本身放行
        JsonNode changed = post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), token);
        assertThat(code(changed)).as("响应：%s", changed).isZero();
    }

    @Test
    void changedPasswordTokenPassesGuard() throws Exception {
        Object[] acc = newUnchangedAccount(1L);
        long accountId = (Long) acc[0];
        String cardNo = uniqueCardNo();
        insertCard(cardNo, insertHolder("mock_guard_ok"), 1);
        assertCode(get("/api/v1/verify/card/by-no?cardNo=" + cardNo, (String) acc[2]), ErrorCode.MUST_CHANGE_PWD);

        assertThat(code(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), (String) acc[2]))).isZero();
        String token = data(relogin(accountId, "GoodPass1")).get("token").asText();
        JsonNode res = get("/api/v1/verify/card/by-no?cardNo=" + cardNo, token);
        assertThat(code(res)).as("响应：%s", res).isZero();
    }

    @Test
    void disabledAccountIsForbidden() throws Exception {
        Object[] acc = newUnchangedAccount(1L);
        long accountId = (Long) acc[0];
        post("/api/v1/admin/verify-accounts/" + accountId + "/action", Map.of("action", "disable"), operatorToken());

        // 旧 token（tv=0）在 AuthFilter 就按 2001 拒绝
        assertCode(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", (String) acc[2]), ErrorCode.UNAUTHORIZED);
        // 按新版本号签发的 token 过得了 AuthFilter，但被守卫以 2002 拦下
        String fresh = jwtSupport.issueVerify(accountId, 1L, 1, "acc", "核销员", 1);
        JsonNode res = get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", fresh);
        assertCode(res, ErrorCode.FORBIDDEN);
        assertThat(msg(res)).isEqualTo("无权限（账号已停用，请联系运营）");
    }

    @Test
    void disabledMerchantSuspendsItsAccounts() throws Exception {
        Object[] acc = newUnchangedAccount(5L);
        long accountId = (Long) acc[0];
        assertThat(code(post("/api/v1/verify/password", Map.of("newPassword", "GoodPass1"), (String) acc[2]))).isZero();
        String token = data(relogin(accountId, "GoodPass1")).get("token").asText();

        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 5");
        JsonNode res = get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", token);
        assertCode(res, ErrorCode.FORBIDDEN);
        assertThat(msg(res)).isEqualTo("无权限（所属景区已停用，请联系运营）");
    }

    @Test
    void loginEndpointIsPublicAndNotGuarded() throws Exception {
        JsonNode res = post("/api/v1/verify/login", Map.of("account", uniqueAccount(), "password", "Wrong1234"), null);
        assertCode(res, ErrorCode.BAD_CREDENTIALS);
    }

    @Test
    void unknownAccountAndOtherEndpoints() throws Exception {
        assertCode(get("/api/v1/verify/card/by-no?cardNo=YQ2600000001", verifyToken(999999L, 1L, 1)),
                ErrorCode.UNAUTHORIZED);
        // 后台与公开接口不受守卫影响
        assertThat(code(get("/api/v1/admin/merchants", operatorToken()))).isZero();
        assertThat(code(get("/api/v1/merchants", null))).isZero();
    }

    private String accountOf(long accountId) {
        return jdbc.queryForObject("SELECT account FROM t_verify_account WHERE id = ?", String.class, accountId);
    }
}
