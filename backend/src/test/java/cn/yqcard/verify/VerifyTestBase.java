package cn.yqcard.verify;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.test.IntegrationTestBase;
import cn.yqcard.verify.mapper.BenefitMapper;
import cn.yqcard.verify.mapper.MerchantMapper;
import cn.yqcard.verify.mapper.VerifyAccountMapper;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 核销域集成测试基类（继承 {@link IntegrationTestBase}：真实 MySQL + Flyway + MockMvc，测试后回滚）。
 * 【基座文件，只读】所有核销域测试都继承本类，这样共享同一个 Spring 上下文缓存，省掉反复启动的时间。
 *
 * <p>跨模块契约的测试替身由 {@link VerifySpiFallbackAutoConfig} 提供（对本 worktree 的所有测试上下文生效）：
 * 上下文里没有真实的 {@link CardSpi} / {@link MerchantSpi} 实现时用 JDBC 替身；有了真实实现则自动让位。
 *
 * <p>造数方法（直接写库，测试结束回滚）：
 * {@link #insertHolder}、{@link #insertCard}、{@link #insertVerifyAccount}、{@link #newTicketToken}、
 * {@link #newManagerToken}；动态码用 {@link #dynamicCode}（按文档 5.5.1 独立实现，用来交叉验证被测代码）。
 */
public abstract class VerifyTestBase extends IntegrationTestBase {

    /** 测试账号统一密码（8 位、含字母数字）。 */
    protected static final String DEFAULT_PWD = "Init1234";

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected YqProperties yqProperties;
    @Autowired
    protected CardSpi cardSpi;
    @Autowired
    protected MerchantSpi merchantSpi;
    @Autowired
    protected MerchantMapper merchantMapper;
    @Autowired
    protected BenefitMapper benefitMapper;
    @Autowired
    protected VerifyRecordMapper verifyRecordMapper;
    @Autowired
    protected VerifyAccountMapper verifyAccountMapper;

    private static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    // ---------- 造数 ----------

    protected static String uuid() {
        return UUID.randomUUID().toString();
    }

    /** 未被占用的 12 位卡号：YQ + 2 位年份 + 8 位序列。 */
    protected static String uniqueCardNo() {
        return String.format("YQ26%08d", Math.floorMod(System.nanoTime() * 7919L, 100_000_000L));
    }

    protected static String uniqueAccount() {
        return "acc" + SEQ.incrementAndGet();
    }

    /** 持卡人：已通过核验、已授权、无删除申请。 */
    protected long insertHolder(String openid) {
        return insertHolder(openid, 1, 1, 0);
    }

    /**
     * 持卡人 t_card_holder（姓名固定「张三」，脱敏后为「张 *」）。
     *
     * @param verifyStatus 学生证核验 0 待审 1 通过 2 驳回
     * @param authStatus   个人信息授权 1 已同意 0 已撤回
     * @param deleteStatus 删除申请 0 正常 1 申请中 2 已删除
     */
    protected long insertHolder(String openid, int verifyStatus, int authStatus, int deleteStatus) {
        long n = SEQ.incrementAndGet();
        String idCard = String.format("14030219900101%04d", Math.floorMod(n, 10000));
        String mobile = String.format("138%08d", Math.floorMod(n * 13L, 100_000_000L));
        return insertReturningId(
                "INSERT INTO t_card_holder (real_name, id_card_enc, id_card_hash, id_card_head, id_card_tail, mobile, mobile_tail,"
                        + " holder_type, verify_status, auth_status, delete_status, openid)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)",
                crypto.encrypt("张三"), crypto.encrypt(idCard), crypto.sha256Hex(idCard), idCard.substring(0, 4), idCard.substring(14),
                crypto.encrypt(mobile), mobile.substring(7), verifyStatus, authStatus, deleteStatus, openid);
    }

    /** 有效卡：起算日 = 今天 − 10 天，到期日 = 今天 + 300 天。 */
    protected long insertCard(String cardNo, Long holderId, int status) {
        return insertCard(cardNo, holderId, status, Yq.today().minusDays(10), Yq.today().plusDays(300), 0);
    }

    protected long insertCard(String cardNo, Long holderId, int status, LocalDate start, LocalDate expire) {
        return insertCard(cardNo, holderId, status, start, expire, 0);
    }

    /** 卡实例 t_card（产品 id = 1，市民渠道，个人自购）。 */
    protected long insertCard(String cardNo, Long holderId, int status, LocalDate start, LocalDate expire, int verifyCount) {
        return insertReturningId(
                "INSERT INTO t_card (card_no, product_id, seq_no, channel_type, source_type, holder_id, status, realname_deadline,"
                        + " start_date, expire_date, verify_count, version)"
                        + " VALUES (?, 1, 1, 2, 1, ?, ?, ?, ?, ?, ?, 0)",
                cardNo, holderId, status, Yq.today().plusDays(90), start, expire, verifyCount);
    }

    /** 核销端账号（密码 {@link #DEFAULT_PWD}，启用）。 */
    protected long insertVerifyAccount(String account, long merchantId, int role, boolean pwdChanged) {
        return insertReturningId(
                "INSERT INTO t_verify_account (account, pwd_hash, real_name, merchant_id, role, status, pwd_changed, token_version, fail_count)"
                        + " VALUES (?, ?, ?, ?, ?, 1, ?, 0, 0)",
                account, ENCODER.encode(DEFAULT_PWD), "核销员" + account, merchantId, role, pwdChanged ? 1 : 0);
    }

    /** 已改过初始密码的检票员 token（景区 merchantId）。 */
    protected String newTicketToken(long merchantId) {
        long id = insertVerifyAccount(uniqueAccount(), merchantId, VerifyTypes.ROLE_TICKET, true);
        return verifyToken(id, merchantId, VerifyTypes.ROLE_TICKET);
    }

    /** 已改过初始密码的景区管理员 token（景区 merchantId）。 */
    protected String newManagerToken(long merchantId) {
        long id = insertVerifyAccount(uniqueAccount(), merchantId, VerifyTypes.ROLE_MANAGER, true);
        return verifyToken(id, merchantId, VerifyTypes.ROLE_MANAGER);
    }

    protected String operatorToken() throws Exception {
        return adminLogin("ops01");
    }

    protected String superAdminToken() throws Exception {
        return adminLogin("admin");
    }

    protected String financeToken() throws Exception {
        return adminLogin("fin01");
    }

    /**
     * 按文档 5.5.1 生成动态码（独立实现，用来交叉验证被测代码）：
     * slice = floor(now / ttl) + offset；code = Base32(HMAC-SHA256(key, cardNo|slice))[0:12]，4-4-4 分组。
     */
    protected String dynamicCode(String cardNo, long sliceOffset) {
        long ttl = paramService.getInt("code.ttl_seconds");
        long slice = Yq.epochSecond() / ttl + sliceOffset;
        String key = yqProperties.getCode().getHmacKeys().split(",")[0].trim();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((cardNo + "|" + slice).getBytes(StandardCharsets.UTF_8));
            String code = base32(digest).substring(0, 12);
            return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** RFC 4648 Base32（字母表 A-Z2-7，无填充）。 */
    static String base32(byte[] data) {
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        StringBuilder sb = new StringBuilder();
        int bits = 0;
        int value = 0;
        for (byte b : data) {
            value = (value << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(alphabet.charAt((value >>> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(alphabet.charAt((value << (5 - bits)) & 31));
        }
        return sb.toString();
    }

    private long insertReturningId(String sql, Object... args) {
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

    // ---------- SPI 测试替身（JDBC） ----------

    /** CardSpi 的 JDBC 替身：只实现核销域用到的方法，其余抛 UnsupportedOperationException。 */
    static class JdbcCardSpi implements CardSpi {
        private final JdbcTemplate jdbc;
        private final cn.yqcard.platform.crypto.CryptoService crypto;

        JdbcCardSpi(JdbcTemplate jdbc, cn.yqcard.platform.crypto.CryptoService crypto) {
            this.jdbc = jdbc;
            this.crypto = crypto;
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
            throw new UnsupportedOperationException("verify tests don't open cards");
        }

        @Override
        public long createPendingCardFromRedeem(long channelOrderId, long productId) {
            throw new UnsupportedOperationException("verify tests don't open cards");
        }

        @Override
        public long createActiveCardForBatch(BatchOpenCmd cmd) {
            throw new UnsupportedOperationException("verify tests don't open cards");
        }

        @Override
        public void renew(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("verify tests don't renew cards");
        }

        @Override
        public void activateAfterDiffPay(long cardId, LocalDate payDate) {
            throw new UnsupportedOperationException("verify tests don't activate cards");
        }

        @Override
        public void markRefunded(long cardId) {
            throw new UnsupportedOperationException("verify tests don't refund cards");
        }

        @Override
        public void onVerifySuccess(long cardId) {
            int n = jdbc.update("UPDATE t_card SET verify_count = verify_count + 1, last_verify_time = NOW()"
                    + " WHERE id = ? AND status = 1", cardId);
            if (n == 0) {
                throw new cn.yqcard.common.BizException(ErrorCode.STATE_NOT_ALLOWED, "卡状态已变更，不能核销");
            }
        }

        @Override
        public void onVerifyCancelled(long cardId) {
            jdbc.update("UPDATE t_card SET verify_count = GREATEST(verify_count - 1, 0) WHERE id = ?", cardId);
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
                        "SELECT real_name, id_card_tail, verify_status, auth_status, delete_status FROM t_card_holder WHERE id = ?",
                        holderId);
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

    /** MerchantSpi 的 JDBC 替身。 */
    static class JdbcMerchantSpi implements MerchantSpi {
        private final JdbcTemplate jdbc;

        JdbcMerchantSpi(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public Optional<MerchantBrief> findMerchant(long merchantId) {
            return jdbc.query("SELECT * FROM t_merchant WHERE id = ?", this::mapMerchant, merchantId).stream().findFirst();
        }

        @Override
        public List<MerchantBrief> listMerchants(Boolean enabledOnly) {
            String sql = "SELECT * FROM t_merchant" + (Boolean.TRUE.equals(enabledOnly) ? " WHERE status = 1" : "")
                    + " ORDER BY sort, id";
            return jdbc.query(sql, this::mapMerchant);
        }

        @Override
        public Optional<BenefitBrief> findBenefit(long merchantId, long productId) {
            return jdbc.query("SELECT * FROM t_benefit WHERE merchant_id = ? AND product_id = ?", this::mapBenefit,
                    merchantId, productId).stream().findFirst();
        }

        private MerchantBrief mapMerchant(ResultSet rs, int n) throws SQLException {
            return new MerchantBrief(
                    rs.getLong("id"),
                    rs.getString("merchant_name"),
                    rs.getInt("merchant_type"),
                    rs.getString("tier"),
                    rs.getString("region_name"),
                    rs.getString("address"),
                    rs.getBigDecimal("lng") == null ? null : rs.getBigDecimal("lng").doubleValue(),
                    rs.getBigDecimal("lat") == null ? null : rs.getBigDecimal("lat").doubleValue(),
                    rs.getString("open_time"),
                    rs.getString("phone"),
                    rs.getString("cover_imgs"),
                    rs.getString("intro"),
                    rs.getInt("sort"),
                    rs.getInt("status"));
        }

        private BenefitBrief mapBenefit(ResultSet rs, int n) throws SQLException {
            String json = rs.getString("exclude_dates");
            List<String> excludeDates = null;
            if (json != null && !json.isBlank()) {
                try {
                    excludeDates = JSON.readValue(json, new TypeReference<List<String>>() {
                    });
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("exclude_dates 不是合法 JSON", e);
                }
            }
            return new BenefitBrief(
                    rs.getLong("id"),
                    rs.getLong("merchant_id"),
                    rs.getLong("product_id"),
                    rs.getInt("benefit_type"),
                    rs.getBigDecimal("discount_rate"),
                    rs.getInt("limit_per_day"),
                    rs.getInt("limit_per_year"),
                    excludeDates,
                    rs.getBigDecimal("settle_price"),
                    rs.getDate("valid_from") == null ? null : rs.getDate("valid_from").toLocalDate(),
                    rs.getDate("valid_to") == null ? null : rs.getDate("valid_to").toLocalDate(),
                    rs.getString("benefit_desc"),
                    rs.getInt("status"));
        }
    }
}
