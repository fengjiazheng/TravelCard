package cn.yqcard.test;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.framework.security.RequireVerifyRole;
import cn.yqcard.platform.admin.AdminUserService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;

/** 鉴权链路：公开接口、四类登录态、角色注解、统一 2001/2002 响应体。 */
class SecurityFlowTest extends IntegrationTestBase {

    /** 测试专用控制器：只在测试上下文里注册，用来验证角色注解。 */
    @TestConfiguration
    static class RoleTestControllers {
        @RestController
        @RequestMapping("/api/v1/admin/test")
        static class AdminTestController {
            @GetMapping("/any")
            public ApiResponse<String> any() {
                return ApiResponse.ok("ok:" + AuthContext.admin().roleCode());
            }

            @GetMapping("/finance-only")
            @RequireAdminRole({AdminUserService.ROLE_FINANCE})
            public ApiResponse<String> financeOnly() {
                return ApiResponse.ok("ok:" + AuthContext.admin().roleCode());
            }
        }

        @RestController
        @RequestMapping("/api/v1/verify/test")
        static class VerifyTestController {
            @GetMapping("/ticket")
            public ApiResponse<String> ticket() {
                return ApiResponse.ok("ok:" + AuthContext.verify().merchantId());
            }

            @GetMapping("/manager-only")
            @RequireVerifyRole(2)
            public ApiResponse<String> managerOnly() {
                return ApiResponse.ok("ok:" + AuthContext.verify().role());
            }
        }

        @RestController
        @RequestMapping("/api/v1/channel/test")
        static class ChannelTestController {
            @GetMapping("/me")
            public ApiResponse<String> me() {
                return ApiResponse.ok("ok:" + AuthContext.channel().channelId());
            }
        }
    }

    @Test
    void healthAndLoginArePublicAndEnvelopeIsStandard() throws Exception {
        JsonNode health = get("/api/v1/health", null);
        assertThat(health.get("code").asInt()).isZero();
        assertThat(health.get("data").get("status").asText()).isEqualTo("UP");
        assertThat(health.has("traceId")).isTrue();

        JsonNode login = post("/api/v1/auth/login", java.util.Map.of("code", "mock:sec-user"), null);
        assertThat(login.get("code").asInt()).isZero();
        assertThat(login.get("data").get("openid").asText()).isEqualTo("mock_mocksec-user");
    }

    @Test
    void missingTokenReturns2001AndWrongAudienceRejected() throws Exception {
        assertCode(get("/api/v1/admin/test/any", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/test/ticket", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/channel/test/me", null), ErrorCode.UNAUTHORIZED);

        String userToken = userToken("aud");
        // 持卡人 token 不能访问后台 / 核销端 / 工会端
        assertCode(get("/api/v1/admin/test/any", userToken), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/test/ticket", userToken), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/channel/test/me", userToken), ErrorCode.UNAUTHORIZED);
        // 伪造 token
        assertCode(get("/api/v1/verify/test/ticket", "not-a-jwt"), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void eachAudienceIsAcceptedOnItsOwnRoutes() throws Exception {
        assertThat(data(get("/api/v1/admin/test/any", adminLogin("ops01"))).asText()).isEqualTo("ok:OPERATOR");
        assertThat(data(get("/api/v1/verify/test/ticket", verifyToken(7, 3, 1))).asText()).isEqualTo("ok:3");
        assertThat(data(get("/api/v1/channel/test/me", channelToken(11))).asText()).isEqualTo("ok:11");
    }

    @Test
    void roleAnnotationsAreEnforced() throws Exception {
        // 财务专属：运营 2002，财务通过，超管恒通过
        assertCode(get("/api/v1/admin/test/finance-only", adminLogin("ops01")), ErrorCode.FORBIDDEN);
        assertThat(data(get("/api/v1/admin/test/finance-only", adminLogin("fin01"))).asText()).isEqualTo("ok:FINANCE");
        assertThat(data(get("/api/v1/admin/test/finance-only", adminLogin("admin"))).asText()).isEqualTo("ok:SUPER_ADMIN");

        // 景区管理员专属：检票员 2002
        assertCode(get("/api/v1/verify/test/manager-only", verifyToken(1, 1, 1)), ErrorCode.FORBIDDEN);
        assertThat(data(get("/api/v1/verify/test/manager-only", verifyToken(2, 1, 2))).asText()).isEqualTo("ok:2");
    }

    @Test
    void notFoundRouteReturnsJsonEnvelope() throws Exception {
        JsonNode body = get("/api/v1/no/such/route", userToken("x"));
        assertThat(body.get("code").asInt()).isEqualTo(404);
    }
}
