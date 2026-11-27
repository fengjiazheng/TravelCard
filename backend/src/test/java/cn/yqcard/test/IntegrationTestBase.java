package cn.yqcard.test;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.JacksonAndAsyncConfig;
import cn.yqcard.framework.security.JwtSupport;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 集成测试基类：真实 MySQL（库名由 TEST_DB 指定）+ Flyway + MockMvc，测试结束后回滚。
 *
 * <p>用法：
 * <pre>
 * class OrderTest extends IntegrationTestBase {
 *     {@code @Test} void createOrder() {
 *         String token = userToken("holder1");
 *         JsonNode data = data(post("/api/v1/orders", Map.of("productId", 1), token));
 *         assertThat(data.get("orderNo").asText()).startsWith("DD");
 *     }
 * }
 * </pre>
 * 断言错误码用 {@code code(post(...))}。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@org.springframework.transaction.annotation.Transactional
public abstract class IntegrationTestBase {
    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JwtSupport jwtSupport;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected OrderService orderService;
    @Autowired
    protected ParamService paramService;
    @Autowired
    protected AuditLogService auditLog;
    @Autowired
    protected NotifyService notifyService;
    @Autowired
    protected CryptoService crypto;
    @Autowired
    protected AdminUserService adminUserService;
    @Autowired
    protected org.springframework.transaction.PlatformTransactionManager txManager;

    // ---------- HTTP ----------

    /** 发请求并返回整个响应体 {code,msg,data,traceId}。 */
    protected JsonNode call(MockHttpServletRequestBuilder request, String bearer) throws Exception {
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).as("HTTP %s 响应应为 JSON: %s", result.getResponse().getStatus(), body).startsWith("{");
        return objectMapper.readTree(body);
    }

    protected JsonNode get(String path, String bearer) throws Exception {
        return call(MockMvcRequestBuilders.get(path), bearer);
    }

    protected JsonNode post(String path, Object body, String bearer) throws Exception {
        return call(MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body == null ? Map.of() : body)), bearer);
    }

    protected JsonNode put(String path, Object body, String bearer) throws Exception {
        return call(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body == null ? Map.of() : body)), bearer);
    }

    /** 成功时返回 data；否则让测试失败并打印 code / msg。 */
    protected JsonNode data(JsonNode envelope) {
        assertThat(envelope.get("code").asInt()).as("期望 code=0，实际响应：%s", envelope).isZero();
        return envelope.get("data");
    }

    protected int code(JsonNode envelope) {
        return envelope.get("code").asInt();
    }

    protected String msg(JsonNode envelope) {
        return envelope.path("msg").asText();
    }

    protected void assertCode(JsonNode envelope, ErrorCode expected) {
        assertThat(code(envelope)).as("响应：%s", envelope).isEqualTo(expected.code());
    }

    // ---------- 登录态 ----------

    /** 用 mock 微信登录换取持卡人 token（openid = mock_&lt;code&gt;）。 */
    protected String userToken(String code) throws Exception {
        JsonNode data = data(post("/api/v1/auth/login", Map.of("code", "mock:" + code), null));
        return data.get("token").asText();
    }

    protected long userId(String code) throws Exception {
        JsonNode data = data(post("/api/v1/auth/login", Map.of("code", "mock:" + code), null));
        return data.get("userId").asLong();
    }

    /** 直接签发核销端 token（不校验数据库里的账号状态；需要真实账号的测试请走登录接口）。 */
    protected String verifyToken(long accountId, long merchantId, int role) {
        return jwtSupport.issueVerify(accountId, merchantId, role, "acc" + accountId, "核销员" + accountId, 0);
    }

    protected String channelToken(long channelId) {
        return jwtSupport.issueChannel(channelId, "工会" + channelId);
    }

    protected String adminToken(String roleCode) {
        return jwtSupport.issueAdmin(9000 + roleCode.hashCode() % 1000, "admin", "测试", roleCode, 0);
    }

    /** 后台默认账号登录（admin / ops01 / fin01，密码 yqcard123）。 */
    protected String adminLogin(String account) throws Exception {
        JsonNode data = data(post("/api/v1/admin/auth/login",
                Map.of("account", account, "password", "yqcard123"), null));
        return data.get("token").asText();
    }

    // ---------- 造数 ----------

    /** 创建一笔待支付订单（走替身订单表），金额由调用方指定。 */
    protected OrderEntity newOrder(long userId, int bizType, String amount) {
        BigDecimal amt = new BigDecimal(amount);
        return orderService.create(userId, bizType, amt, amt);
    }

    /** 模拟支付成功：等价于微信回调。 */
    protected JsonNode paySuccess(String orderNo) throws Exception {
        return post("/api/v1/dev/pay/" + orderNo, null, null);
    }

    /**
     * 在一个「独立提交」的新事务里执行（REQUIRES_NEW，挂起测试自身的回滚事务）。
     * 用于验证「事务提交后才会发生的事情」，例如支付成功事件（afterCommit 才发布）。
     * 注意：这里写入的数据不会随测试回滚，需要自行清理。
     */
    protected <T> T inNewTransaction(Callable<T> callable) throws Exception {
        org.springframework.transaction.support.TransactionTemplate template =
                new org.springframework.transaction.support.TransactionTemplate(txManager);
        template.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> {
            try {
                return callable.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    protected static String dateTimeNow() {
        return java.time.LocalDateTime.now().format(JacksonAndAsyncConfig.DATE_TIME);
    }
}
