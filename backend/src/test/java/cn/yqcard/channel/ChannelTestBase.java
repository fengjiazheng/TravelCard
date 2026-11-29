package cn.yqcard.channel;

import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.context.TestExecutionListeners;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 工会渠道集成测试基类（继承 {@link IntegrationTestBase}：真实 MySQL + Flyway + MockMvc，测试后回滚）。
 * 所有 channel 的测试都继承本类，共享同一个 Spring 上下文缓存。
 *
 * <p>跨模块契约的测试替身由 {@link ChannelSpiFallbackAutoConfig} 提供：上下文里没有真实的
 * {@link CardSpi} / {@link ProductSpi} 时用 JDBC 替身（读写真实表、加入调用方事务），有了真实实现则自动让位。
 *
 * <p>造数方法（直接写库，随测试事务回滚；需要跨事务可见的用 {@link #inNewTransaction} 包起来）：
 * {@link #insertChannel}、{@link #insertChannelOrder}、{@link #insertRedeemCode}、{@link #insertHolder}、
 * {@link #insertCard}；测试用 xlsx 用 {@link #xlsx(List)} 独立生成（不依赖被测代码）。
 *
 * <p>已提交的数据（名单导入逐行 REQUIRES_NEW、inNewTransaction 的造数）由 {@link ChannelCommittedDataCleaner}
 * 在每个测试类结束后清掉；@BeforeEach 再兜底清一次（上次进程崩溃留下的）。
 */
@TestExecutionListeners(mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS,
        listeners = ChannelCommittedDataCleaner.class)
public abstract class ChannelTestBase extends IntegrationTestBase {

    protected static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    /** 兑换码字符集（文档 5.2.1：去掉 O I L 与 0 1）。 */
    protected static final String CODE_CHARSET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private static final AtomicLong SEQ = new AtomicLong(Math.floorMod(System.nanoTime(), 1_000_000));
    private static final AtomicLong CARD_SEQ = new AtomicLong(Math.floorMod(System.nanoTime() * 7919L, 100_000_000L));

    @Autowired
    protected YqProperties yqProperties;
    @Autowired
    protected CardSpi cardSpi;
    @Autowired
    protected ProductSpi productSpi;

    @BeforeEach
    void resetChannelStubsAndSweep() throws Exception {
        JdbcCardSpi.reset();
        // 此时测试事务刚开、还没碰任何行，新事务里的 DELETE 不会撞锁
        inNewTransaction(() -> {
            ChannelCommittedDataCleaner.sweep(jdbc, yqProperties);
            return null;
        });
    }

    // ---------- 登录态 ----------

    protected String operatorToken() throws Exception {
        return adminLogin("ops01");
    }

    protected String superAdminToken() throws Exception {
        return adminLogin("admin");
    }

    protected String financeToken() throws Exception {
        return adminLogin("fin01");
    }

    // ---------- 造数 ----------

    /** 工会单位 t_channel（启用状态可指定；手机号加密存储）。 */
    protected long insertChannel(String channelName, String contactName, String mobile, int status) {
        String inviteCode = "T" + String.format("%07d", Math.floorMod(SEQ.incrementAndGet(), 10_000_000L));
        return insertReturningId(
                "INSERT INTO t_channel (channel_name, unit_type, contact_name, contact_mobile, contact_mobile_tail,"
                        + " invite_code, status) VALUES (?, 1, ?, ?, ?, ?, ?)",
                channelName, contactName, crypto.encrypt(mobile), mobile.substring(mobile.length() - 4), inviteCode, status);
    }

    /** 团购单 t_channel_order（单价固定 93.00；pay_status 随状态推断：执行中 / 已完成视为已付款）。 */
    protected long insertChannelOrder(long channelId, long productId, int cardQty, int deliverMode, int source,
                                      int status) {
        String orderNo = "GHT" + String.format("%011d", Math.floorMod(SEQ.incrementAndGet(), 100_000_000_000L));
        String channelName = jdbc.queryForObject("SELECT channel_name FROM t_channel WHERE id = ?", String.class, channelId);
        return insertReturningId(
                "INSERT INTO t_channel_order (order_no, channel_id, channel_name, product_id, card_qty, unit_price,"
                        + " total_amount, deliver_mode, source, status, pay_type, pay_status, invoice_type, invoice_status,"
                        + " activated_count) VALUES (?, ?, ?, ?, ?, 93.00, ?, ?, ?, ?, 1, ?, 1, 0, 0)",
                orderNo, channelId, channelName, productId, cardQty, new java.math.BigDecimal("93.00").multiply(
                        java.math.BigDecimal.valueOf(cardQty)), deliverMode, source, status,
                status >= 2 ? 1 : 0);
    }

    /** 兑换码 t_redeem_code（码由调用方给；未使用的测试码用 {@link #randomCode()} 生成）。 */
    protected long insertRedeemCode(String code, long orderId, long productId, int status, LocalDateTime expireTime) {
        return insertReturningId(
                "INSERT INTO t_redeem_code (code, channel_order_id, product_id, batch_no, status, expire_time)"
                        + " VALUES (?, ?, ?, ?, ?, ?)",
                code, orderId, productId, "B" + String.format("%014d", Math.floorMod(SEQ.incrementAndGet(), 10_000_000_000_000L)),
                status, expireTime);
    }

    /** 实名人 t_card_holder（姓名 / 身份证 / 手机号加密存储，hash 用于检索）。 */
    protected long insertHolder(String realName, String idCard, String mobile) {
        return insertReturningId(
                "INSERT INTO t_card_holder (real_name, id_card_enc, id_card_hash, id_card_head, id_card_tail, mobile,"
                        + " mobile_tail, holder_type, verify_status, auth_status, delete_status)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, 1, 1, 1, 0)",
                crypto.encrypt(realName), crypto.encrypt(idCard), crypto.sha256Hex(idCard), idCard.substring(0, 4),
                idCard.substring(14), crypto.encrypt(mobile), mobile.substring(7));
    }

    /** 卡实例 t_card（工会渠道；sourceType 2 兑换码 / 3 批量开卡；起算日 = 今天，到期日 = 今天 + 364 天）。 */
    protected long insertCard(long channelOrderId, Long holderId, int sourceType, int status, int verifyCount) {
        return insertReturningId(
                "INSERT INTO t_card (card_no, product_id, seq_no, channel_order_id, channel_type, source_type, holder_id,"
                        + " status, realname_deadline, start_date, activate_time, expire_date, verify_count, version)"
                        + " VALUES (?, 1, 1, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                "YQ26" + String.format("%08d", Math.floorMod(CARD_SEQ.incrementAndGet(), 100_000_000L)),
                channelOrderId, sourceType, holderId, status, Yq.today().plusDays(90), Yq.today(),
                status == 0 ? null : Yq.today().atStartOfDay(), Yq.today().plusDays(364), verifyCount);
    }

    /** 进程内唯一的 12 位兑换码（按 31 进制编码递增序号，字符集与文档一致）。 */
    protected static String randomCode() {
        long n = SEQ.incrementAndGet();
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(CODE_CHARSET.charAt((int) Math.floorMod(n, CODE_CHARSET.length())));
            n /= CODE_CHARSET.length();
        }
        return sb.toString();
    }

    /**
     * 校验位正确的 18 位身份证号：前 17 位由调用方给（同一测试内各不相同），末位按 ISO 7064 MOD 11-2 计算。
     */
    protected static String validIdCard(String seq17) {
        int[] weights = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
        int sum = 0;
        for (int i = 0; i < 17; i++) {
            sum += (seq17.charAt(i) - '0') * weights[i];
        }
        return seq17 + "10X98765432".charAt(sum % 11);
    }

    /** 用 POI 独立生成一份 xlsx（首行 whatever 调用方给；数值写成数值单元格，其余写成文本）。 */
    protected static byte[] xlsx(List<List<Object>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("名单");
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r);
                List<Object> values = rows.get(r);
                for (int c = 0; c < values.size(); c++) {
                    Object v = values.get(c);
                    if (v == null) {
                        continue;
                    }
                    Cell cell = row.createCell(c);
                    if (v instanceof Number n) {
                        cell.setCellValue(n.doubleValue());
                    } else {
                        cell.setCellValue(v.toString());
                    }
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------- HTTP ----------

    /** multipart 请求（名单导入）：file + 表单字段；返回响应体 JSON。 */
    protected JsonNode multipart(String path, byte[] file, String fileName, Map<String, String> params, String bearer)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = MockMvcRequestBuilders.multipart(path)
                .file(new MockMultipartFile("file", fileName, XLSX_MIME, file));
        params.forEach(request::param);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** multipart 请求但缺 file 部分（用来测缺参）。 */
    protected JsonNode multipartWithoutFile(String path, Map<String, String> params, String bearer) throws Exception {
        MockMultipartHttpServletRequestBuilder request = MockMvcRequestBuilders.multipart(path);
        params.forEach(request::param);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 文件流导出：返回整个响应（头 + 字节）。 */
    protected MockHttpServletResponse download(String path, String bearer) throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get(path)
                .header("Authorization", "Bearer " + bearer)
                .accept(MediaType.ALL)).andReturn();
        return (MockHttpServletResponse) result.getResponse();
    }

    protected long insertReturningId(String sql, Object... args) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("no generated key for: " + sql);
        }
        return key.longValue();
    }

    protected Integer count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** 当前上下文里的 CardSpi 是否为测试替身（合并后真实实现存在时为 false）。 */
    protected boolean cardSpiIsJdbcStub() {
        return cardSpi instanceof JdbcCardSpi;
    }

    /** 只对测试替身有效的断言（失败注入、调用记录）在真实实现下跳过。 */
    protected void assumeJdbcCardSpiStub() {
        Assumptions.assumeTrue(cardSpiIsJdbcStub(), "CardSpi 已是真实实现：跳过只对 JDBC 替身有效的用例");
    }

    protected static LocalDate today() {
        return Yq.today();
    }

    protected static LocalDate tomorrow() {
        return Yq.today().plusDays(1);
    }

    protected static LocalDate yesterday() {
        return Yq.today().minusDays(1);
    }

    /** 截止日当天 23:59:59（文档 5.13 #8：截止日当天 23:59:59 前兑换均有效）。 */
    protected static LocalDateTime endOfDay(LocalDate date) {
        return date.atTime(23, 59, 59);
    }

    /** 断言字段为 null 或（non_null 序列化下）被省略。 */
    protected static void assertNullOrAbsent(JsonNode node, String field) {
        assertThat(!node.has(field) || node.get(field).isNull()).as("%s 应为空，实际：%s", field, node).isTrue();
    }

    // ---------- SPI 测试替身（JDBC，加入调用方事务） ----------

    /**
     * {@link CardSpi} 的 JDBC 替身：按文档 5.2.3 / 5.3.3 的语义直接写 t_card / t_card_holder，
     * 这样进度统计、对账单、名单去重等只读查询在测试里走的是真实数据。
     * 只实现 channel 用到的方法，其余抛 UnsupportedOperationException。
     */
    public static class JdbcCardSpi implements CardSpi {
        private static final AtomicReference<RuntimeException> NEXT_REDEEM_FAILURE = new AtomicReference<>();
        private static final AtomicReference<RuntimeException> NEXT_BATCH_FAILURE = new AtomicReference<>();
        private static final List<BatchOpenCmd> BATCH_CALLS = new CopyOnWriteArrayList<>();

        private final JdbcTemplate jdbc;
        private final CryptoService crypto;
        private final ParamService paramService;

        JdbcCardSpi(JdbcTemplate jdbc, CryptoService crypto, ParamService paramService) {
            this.jdbc = jdbc;
            this.crypto = crypto;
            this.paramService = paramService;
        }

        public static void reset() {
            NEXT_REDEEM_FAILURE.set(null);
            NEXT_BATCH_FAILURE.set(null);
            BATCH_CALLS.clear();
        }

        /** 让下一次兑换开卡抛出给定异常（测「开卡失败整单回滚」）。 */
        public static void failNextRedeem(RuntimeException e) {
            NEXT_REDEEM_FAILURE.set(e);
        }

        /** 让下一次名单开卡抛出给定异常。 */
        public static void failNextBatch(RuntimeException e) {
            NEXT_BATCH_FAILURE.set(e);
        }

        public static List<BatchOpenCmd> batchCalls() {
            return List.copyOf(BATCH_CALLS);
        }

        @Override
        public Optional<CardBrief> findByCardNo(String cardNo) {
            return jdbc.query("SELECT * FROM t_card WHERE card_no = ?", this::map, cardNo).stream().findFirst();
        }

        @Override
        public Optional<CardBrief> findById(long cardId) {
            return jdbc.query("SELECT * FROM t_card WHERE id = ?", this::map, cardId).stream().findFirst();
        }

        @Override
        public List<CardBrief> listByOrder(long orderId) {
            return jdbc.query("SELECT * FROM t_card WHERE order_id = ?", this::map, orderId);
        }

        @Override
        public List<Long> createPendingCardsForOrder(long orderId, long productId, int channelType, int qty) {
            throw new UnsupportedOperationException("channel tests don't open cards for orders");
        }

        @Override
        public long createPendingCardFromRedeem(long channelOrderId, long productId) {
            RuntimeException failure = NEXT_REDEEM_FAILURE.getAndSet(null);
            if (failure != null) {
                throw failure;
            }
            return insertCard(uniqueCardNo(), productId, channelOrderId, 2, null, 0);
        }

        @Override
        public long createActiveCardForBatch(BatchOpenCmd cmd) {
            RuntimeException failure = NEXT_BATCH_FAILURE.getAndSet(null);
            if (failure != null) {
                throw failure;
            }
            BATCH_CALLS.add(cmd);
            String hash = crypto.sha256Hex(cmd.idCardNo());
            int limit = paramService.getInt("card.per_id_limit");
            Integer held = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id"
                            + " WHERE h.id_card_hash = ? AND c.status IN (1, 3, 5)", Integer.class, hash);
            if (held != null && held >= limit) {
                throw cn.yqcard.framework.spi.SpiModels.reject("该身份证已持有 " + limit + " 张卡");
            }
            // 与真实实现一致（文档 5.3.2 规则 6）：同一团购单内同一证件只开一张卡
            Integer sameOrder = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_card WHERE channel_order_id = ? AND holder_id IN"
                            + " (SELECT id FROM t_card_holder WHERE id_card_hash = ?)",
                    Integer.class, cmd.channelOrderId(), hash);
            if (sameOrder != null && sameOrder > 0) {
                throw cn.yqcard.framework.spi.SpiModels.reject("本单已为该证件开卡");
            }
            List<Long> holders = jdbc.queryForList("SELECT id FROM t_card_holder WHERE id_card_hash = ?", Long.class, hash);
            final long holderId = holders.isEmpty() ? insertHolderRow(cmd, hash) : holders.get(0);
            return insertCard(uniqueCardNo(), cmd.productId(), cmd.channelOrderId(), 3, holderId, 1);
        }

        private long insertHolderRow(BatchOpenCmd cmd, String hash) {
            String idCard = cmd.idCardNo();
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO t_card_holder (real_name, id_card_enc, id_card_hash, id_card_head, id_card_tail,"
                                + " mobile, mobile_tail, holder_type, verify_status, auth_status, delete_status)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, 1, 1, 1, 0)", Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, crypto.encrypt(cmd.realName()));
                ps.setString(2, crypto.encrypt(idCard));
                ps.setString(3, hash);
                ps.setString(4, idCard.substring(0, 4));
                ps.setString(5, idCard.substring(14));
                ps.setString(6, crypto.encrypt(cmd.mobile()));
                ps.setString(7, cmd.mobile().substring(7));
                return ps;
            }, keyHolder);
            return keyHolder.getKey().longValue();
        }

        @Override
        public void renew(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("channel tests don't renew cards");
        }

        @Override
        public void activateAfterDiffPay(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("channel tests don't activate cards");
        }

        @Override
        public void markRefunded(long cardId) {
            throw new UnsupportedOperationException("channel tests don't refund cards");
        }

        @Override
        public void onVerifySuccess(long cardId) {
            throw new UnsupportedOperationException("channel tests don't verify cards");
        }

        @Override
        public void onVerifyCancelled(long cardId) {
            throw new UnsupportedOperationException("channel tests don't verify cards");
        }

        /** 文档 5.2.3 / 5.3.3：起算日 = 今天，到期日 = 今天 + 364 天，待实名截止 = 今天 + 90 天。 */
        private long insertCard(String cardNo, long productId, Long channelOrderId, int sourceType, Long holderId,
                                int status) {
            Long channelId = channelIdOf(channelOrderId);
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO t_card (card_no, product_id, seq_no, channel_order_id, channel_id, channel_type,"
                                + " source_type, holder_id, status, realname_deadline, start_date, activate_time,"
                                + " expire_date, verify_count, version)"
                                + " VALUES (?, ?, 1, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, 0, 0)", Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, cardNo);
                ps.setLong(2, productId);
                ps.setObject(3, channelOrderId);
                ps.setObject(4, channelId);
                ps.setInt(5, sourceType);
                ps.setObject(6, holderId);
                ps.setInt(7, status);
                ps.setObject(8, Yq.today().plusDays(90));
                ps.setObject(9, Yq.today());
                ps.setObject(10, status == 0 ? null : Yq.now());
                ps.setObject(11, Yq.expireDateOf(Yq.today()));
                return ps;
            }, keyHolder);
            return keyHolder.getKey().longValue();
        }

        private Long channelIdOf(Long channelOrderId) {
            if (channelOrderId == null) {
                return null;
            }
            List<Long> channelIds = jdbc.queryForList("SELECT channel_id FROM t_channel_order WHERE id = ?",
                    Long.class, channelOrderId);
            return channelIds.isEmpty() ? null : channelIds.get(0);
        }

        private static String uniqueCardNo() {
            return "YQ" + String.format("%02d", Yq.today().getYear() % 100)
                    + String.format("%08d", Math.floorMod(CARD_SEQ.incrementAndGet(), 100_000_000L));
        }

        private CardBrief map(ResultSet rs, int rowNum) throws SQLException {
            Long holderId = rs.getObject("holder_id") == null ? null : rs.getLong("holder_id");
            String holderMask = null;
            String idCardTail = null;
            Integer holderVerifyStatus = null;
            Integer holderAuthStatus = null;
            Integer holderDeleteStatus = null;
            if (holderId != null) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT real_name, id_card_tail, verify_status, auth_status, delete_status FROM t_card_holder"
                                + " WHERE id = ?", holderId);
                if (!rows.isEmpty()) {
                    Map<String, Object> h = rows.get(0);
                    holderMask = Yq.Masks.name(crypto.decrypt((String) h.get("real_name")));
                    idCardTail = (String) h.get("id_card_tail");
                    holderVerifyStatus = ((Number) h.get("verify_status")).intValue();
                    holderAuthStatus = ((Number) h.get("auth_status")).intValue();
                    holderDeleteStatus = ((Number) h.get("delete_status")).intValue();
                }
            }
            return new CardBrief(
                    rs.getLong("id"),
                    rs.getString("card_no"),
                    rs.getLong("product_id"),
                    rs.getObject("order_id") == null ? null : rs.getLong("order_id"),
                    rs.getObject("channel_order_id") == null ? null : rs.getLong("channel_order_id"),
                    rs.getInt("channel_type"),
                    rs.getInt("source_type"),
                    holderId,
                    rs.getInt("status"),
                    rs.getDate("realname_deadline") == null ? null : rs.getDate("realname_deadline").toLocalDate(),
                    rs.getDate("start_date") == null ? null : rs.getDate("start_date").toLocalDate(),
                    rs.getDate("expire_date") == null ? null : rs.getDate("expire_date").toLocalDate(),
                    rs.getInt("verify_count"),
                    holderMask,
                    idCardTail,
                    holderVerifyStatus,
                    holderAuthStatus,
                    holderDeleteStatus);
        }
    }

    /** {@link ProductSpi} 的 JDBC 替身：直接读初始化数据所在的 t_card_product / t_price_rule。 */
    static class JdbcProductSpi implements ProductSpi {
        private final JdbcTemplate jdbc;

        JdbcProductSpi(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public Optional<ProductBrief> getProduct(long productId) {
            return jdbc.query("SELECT * FROM t_card_product WHERE id = ?", (rs, n) -> new ProductBrief(
                    rs.getLong("id"),
                    rs.getString("product_name"),
                    rs.getInt("valid_days"),
                    rs.getInt("realname_limit_days"),
                    rs.getString("benefit_desc"),
                    rs.getString("usage_rules"),
                    rs.getString("refund_rule_text"),
                    rs.getInt("status")), productId).stream().findFirst();
        }

        @Override
        public Optional<PriceRuleBrief> getPriceRule(long priceRuleId) {
            return jdbc.query("SELECT * FROM t_price_rule WHERE id = ?", this::map, priceRuleId).stream().findFirst();
        }

        @Override
        public List<PriceRuleBrief> listPriceRules(long productId, Integer channelType) {
            String sql = "SELECT * FROM t_price_rule WHERE product_id = ?"
                    + (channelType == null ? "" : " AND channel_type = ?") + " ORDER BY min_qty, id";
            return channelType == null
                    ? jdbc.query(sql, this::map, productId)
                    : jdbc.query(sql, this::map, productId, channelType);
        }

        private PriceRuleBrief map(ResultSet rs, int n) throws SQLException {
            return new PriceRuleBrief(
                    rs.getLong("id"),
                    rs.getLong("product_id"),
                    rs.getInt("channel_type"),
                    rs.getBigDecimal("price"),
                    rs.getInt("min_qty"),
                    rs.getInt("max_qty"),
                    rs.getInt("stock_limit"),
                    rs.getInt("sold_count"),
                    rs.getInt("status"));
        }
    }
}
