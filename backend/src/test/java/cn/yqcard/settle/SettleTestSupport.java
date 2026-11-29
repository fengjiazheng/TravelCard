package cn.yqcard.settle;

import cn.yqcard.common.Yq;
import cn.yqcard.test.IntegrationTestBase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * settle 模块集成测试基类：真实 MySQL + MockMvc + 测试结束回滚（继承 {@link IntegrationTestBase}）。
 * 跨模块 SPI 的 JDBC 替身由 {@link SettleSpiFallbackAutoConfig} 自动注册，这里不需要再 @Import。
 *
 * <p>造数一律用 JDBC 直接写表（测试事务内，自动回滚）；固定景区取 V1 初始化数据：
 * 1 娘子关景区 25.00、2 藏山景区 25.00、3 冠山景区 18.00、4 固关长城 18.00、5 翠枫山 18.00、6 大汖温泉 30.00（均为卡产品 1）。
 *
 * <p>注意 t_verify_record 的唯一索引 uk_card_merchant_active(card_id, merchant_id, active_date)：
 * 同卡同景区同日只能有一条有效记录，造数时请用不同的核销日期。
 *
 * <p>涉及「上月」的用例用 {@link #lastMonth()} / {@link #lastMonthDay(int, int)} 按 {@link Yq#today()} 动态算，不写死月份；
 * 封顶算法走查用文档里的固定日期（算法只看传入的月份，与「今天」无关）。
 */
public abstract class SettleTestSupport extends IntegrationTestBase {

    protected static final long M_NIANGZIGUAN = 1L;
    protected static final long M_CANGSHAN = 2L;
    protected static final long M_GUANSHAN = 3L;
    protected static final String M_NIANGZIGUAN_NAME = "娘子关景区";
    protected static final String M_CANGSHAN_NAME = "藏山景区";
    protected static final String M_GUANSHAN_NAME = "冠山景区";
    /** 2026-11：文档 5.9.4 走查示例所在月份（只用于封顶算法这种与「今天」无关的用例）。 */
    protected static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    protected static final String NOV = "2026-11";

    private static final AtomicLong CARD_SEQ = new AtomicLong(900000);
    private static final AtomicLong ACCOUNT_SEQ = new AtomicLong(7000);

    // ------------------------------------------------------------------ 月份

    /** 上月（Asia/Shanghai）。 */
    protected static YearMonth lastMonth() {
        return YearMonth.from(Yq.today()).minusMonths(1);
    }

    protected static String lastMonthStr() {
        return lastMonth().toString();
    }

    /** 上月某天某点（day 超出当月天数时取月末）。 */
    protected static LocalDateTime lastMonthDay(int day, int hour) {
        YearMonth m = lastMonth();
        return m.atDay(Math.min(day, m.lengthOfMonth())).atTime(hour, 0);
    }

    protected static String monthOf(LocalDate date) {
        return YearMonth.from(date).toString();
    }

    // ------------------------------------------------------------------ 造数

    /** 有效卡（status=1），起算日 = 今天 − 2 年（保证早于任何测试月份），到期日 +364 天。 */
    protected long seedCard() {
        return seedCard(Yq.today().minusYears(2));
    }

    /** 有效卡（status=1），卡号自动生成，指定起算日。 */
    protected long seedCard(LocalDate startDate) {
        String cardNo = "YQ26" + String.format("%08d", CARD_SEQ.incrementAndGet() % 100000000);
        jdbc.update("INSERT INTO t_card (card_no, product_id, seq_no, channel_type, source_type, status, start_date,"
                        + " expire_date, verify_count) VALUES (?, 1, 1, 2, 1, 1, ?, ?, 0)",
                cardNo, startDate, startDate.plusDays(364));
        return jdbc.queryForObject("SELECT id FROM t_card WHERE card_no = ?", Long.class, cardNo);
    }

    protected String cardNoOf(long cardId) {
        return jdbc.queryForObject("SELECT card_no FROM t_card WHERE id = ?", String.class, cardId);
    }

    protected String merchantName(long merchantId) {
        return jdbc.queryForObject("SELECT merchant_name FROM t_merchant WHERE id = ?", String.class, merchantId);
    }

    /** 核销端账号（已改初始密码、启用）。 */
    protected long seedVerifyAccount(String account, String realName, long merchantId, int role) {
        jdbc.update("INSERT INTO t_verify_account (account, pwd_hash, real_name, merchant_id, role, status, pwd_changed)"
                        + " VALUES (?, 'x', ?, ?, ?, 1, 1)",
                account + ACCOUNT_SEQ.incrementAndGet(), realName, merchantId, role);
        return jdbc.queryForObject("SELECT MAX(id) FROM t_verify_account", Long.class);
    }

    /** 有效、计费、未挂结算单的核销记录（扫码，核销员账号 0）；active_date = 核销日期。 */
    protected long seedVerifyRecord(long cardId, long merchantId, LocalDateTime verifyTime, String settlePrice) {
        return seedVerifyRecord(cardId, merchantId, merchantName(merchantId), verifyTime, settlePrice, 1, 0L);
    }

    /** 有效、计费、未挂结算单的核销记录（可指定商户名）。 */
    protected long seedVerifyRecord(long cardId, long merchantId, String merchantName, LocalDateTime verifyTime,
                                    String settlePrice) {
        return seedVerifyRecord(cardId, merchantId, merchantName, verifyTime, settlePrice, 1, 0L);
    }

    /** 有效、计费、未挂结算单的核销记录，可指定核销方式（1 扫码 2 手输 3 补录）与核销员账号 id。 */
    protected long seedVerifyRecord(long cardId, long merchantId, LocalDateTime verifyTime, String settlePrice,
                                    int verifyType, long accountId) {
        return seedVerifyRecord(cardId, merchantId, merchantName(merchantId), verifyTime, settlePrice, verifyType,
                accountId, "张 *", null);
    }

    protected long seedVerifyRecord(long cardId, long merchantId, String merchantName, LocalDateTime verifyTime,
                                    String settlePrice, int verifyType, long accountId) {
        return seedVerifyRecord(cardId, merchantId, merchantName, verifyTime, settlePrice, verifyType, accountId,
                "张 *", null);
    }

    protected long seedVerifyRecord(long cardId, long merchantId, String merchantName, LocalDateTime verifyTime,
                                    String settlePrice, int verifyType, long accountId, String holderMask,
                                    String supplementReason) {
        String cardNo = cardNoOf(cardId);
        jdbc.update("INSERT INTO t_verify_record (card_id, card_no, holder_mask, merchant_id, merchant_name, account_id,"
                        + " verify_time, verify_date, verify_type, request_id, status, active_date, settle_price,"
                        + " supplement_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?)",
                cardId, cardNo, holderMask, merchantId, merchantName, accountId, verifyTime,
                verifyTime.toLocalDate(), verifyType, "req-" + UUID.randomUUID(), verifyTime.toLocalDate(),
                new BigDecimal(settlePrice), supplementReason);
        return jdbc.queryForObject("SELECT id FROM t_verify_record WHERE card_id = ? AND merchant_id = ? AND active_date = ?",
                Long.class, cardId, merchantId, verifyTime.toLocalDate());
    }

    /** 把核销记录挂到结算单上（等价于出单时的 attachStatement）。 */
    protected void attachRecords(long statementId, long... recordIds) {
        for (long recordId : recordIds) {
            jdbc.update("UPDATE t_verify_record SET statement_id = ? WHERE id = ?", statementId, recordId);
        }
    }

    /** 运营逐笔复核：标为不计费（或恢复计费）。 */
    protected void markExclude(long recordId, boolean exclude, String reason) {
        jdbc.update("UPDATE t_verify_record SET settle_exclude = ?, exclude_reason = ?, exclude_time = NOW() WHERE id = ?",
                exclude ? 1 : 0, reason, recordId);
    }

    /**
     * 结算单：2 笔 × unitPrice 的按次金额，红字 0、封顶 0，确认截止日 = 结算月份次月 10 日，版本 1。
     * 其余字段（金额、截止日、轮次等）需要时在测试里用 {@link #updateStatement} 调整。
     */
    protected long seedStatement(long merchantId, String settleMonth, int status, String unitPrice) {
        return seedStatement(merchantId, settleMonth, status, unitPrice, 2);
    }

    /** 结算单：verifyCount 笔 × unitPrice。 */
    protected long seedStatement(long merchantId, String settleMonth, int status, String unitPrice, int verifyCount) {
        BigDecimal amount = new BigDecimal(unitPrice).multiply(BigDecimal.valueOf(verifyCount));
        jdbc.update("INSERT INTO t_settle_statement (merchant_id, merchant_name, settle_month, version, verify_count,"
                        + " unit_price, count_amount, adjust_amount, cap_deduction, payable_amount, status,"
                        + " confirm_deadline, review_rounds) VALUES (?, ?, ?, 1, ?, ?, ?, 0, 0, ?, ?, ?, 0)",
                merchantId, merchantName(merchantId), settleMonth, verifyCount, new BigDecimal(unitPrice), amount, amount,
                status, LocalDate.parse(settleMonth + "-01").plusMonths(1).withDayOfMonth(10));
        return jdbc.queryForObject("SELECT id FROM t_settle_statement WHERE merchant_id = ? AND settle_month = ?",
                Long.class, merchantId, settleMonth);
    }

    /** 结算明细行（只追加）：核销明细 / 红字冲减，带卡信息。 */
    protected long seedItem(long statementId, int itemType, Long verifyRecordId, long cardId, LocalDateTime verifyTime,
                            String amount, String remark) {
        jdbc.update("INSERT INTO t_settle_item (statement_id, verify_record_id, item_type, version, card_id, card_no_tail,"
                        + " holder_mask, verify_time, qty, unit_price, amount, remark)"
                        + " VALUES (?, ?, ?, 1, ?, ?, '张 *', ?, 1, ?, ?, ?)",
                statementId, verifyRecordId, itemType, cardId, Yq.Masks.tail(cardNoOf(cardId), 4), verifyTime,
                new BigDecimal(amount), new BigDecimal(amount), remark);
        return jdbc.queryForObject("SELECT MAX(id) FROM t_settle_item WHERE statement_id = ?", Long.class, statementId);
    }

    /** 结算明细行（只追加）：封顶核减行，没有核销记录与核销时间。 */
    protected long seedCapItem(long statementId, long cardId, String amount, String remark) {
        jdbc.update("INSERT INTO t_settle_item (statement_id, item_type, version, card_id, card_no_tail, holder_mask,"
                        + " qty, unit_price, amount, remark) VALUES (?, 3, 1, ?, ?, '张 *', 1, 0, ?, ?)",
                statementId, cardId, Yq.Masks.tail(cardNoOf(cardId), 4), new BigDecimal(amount), remark);
        return jdbc.queryForObject("SELECT MAX(id) FROM t_settle_item WHERE statement_id = ?", Long.class, statementId);
    }

    // ------------------------------------------------------------------ 断言辅助

    /** 金额断言：按 compareTo 比较（本版 AssertJ 的 isEqualByComparingTo 有泛型问题）。 */
    protected static void assertMoney(Object actual, String expected) {
        BigDecimal value = actual instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(actual));
        assertThat(value.compareTo(new BigDecimal(expected))).as("金额应为 %s，实际 %s", expected, value).isZero();
    }

    protected void updateStatement(long statementId, String setClause, Object... args) {
        Object[] sqlArgs = new Object[args.length + 1];
        System.arraycopy(args, 0, sqlArgs, 0, args.length);
        sqlArgs[args.length] = statementId;
        jdbc.update("UPDATE t_settle_statement SET " + setClause + " WHERE id = ?", sqlArgs);
    }

    /** 确认截止日改到未来 / 过去，测确认与逾期。 */
    protected void setDeadline(long statementId, LocalDate deadline) {
        updateStatement(statementId, "confirm_deadline = ?", deadline);
    }

    protected Map<String, Object> statementRow(long statementId) {
        return jdbc.queryForMap("SELECT * FROM t_settle_statement WHERE id = ?", statementId);
    }

    protected <T> T statementField(long statementId, String column, Class<T> type) {
        return jdbc.queryForObject("SELECT " + column + " FROM t_settle_statement WHERE id = ?", type, statementId);
    }

    protected List<Map<String, Object>> itemsOf(long statementId) {
        return jdbc.queryForList("SELECT * FROM t_settle_item WHERE statement_id = ? ORDER BY item_type, verify_time, id",
                statementId);
    }

    protected List<Map<String, Object>> notifyLogs(String scene) {
        return jdbc.queryForList("SELECT * FROM t_notify_log WHERE scene = ? ORDER BY id", scene);
    }

    protected List<Map<String, Object>> auditLogs(String action) {
        return jdbc.queryForList("SELECT * FROM t_audit_log WHERE action = ? ORDER BY id", action);
    }

    protected int countRecords(String where, Object... args) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM t_verify_record WHERE " + where, Integer.class, args);
        return count == null ? 0 : count;
    }

    /** 文件流请求（xlsx 导出）：返回原始响应，用 getContentAsByteArray() 取内容。 */
    protected org.springframework.test.web.servlet.MvcResult getRaw(String path, String bearer) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)
                .header("Authorization", "Bearer " + bearer)).andReturn();
    }

    /** 用 POI 读出导出的 xlsx。 */
    protected static org.apache.poi.xssf.usermodel.XSSFWorkbook readXlsx(byte[] content) throws Exception {
        return new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(content));
    }

    /** 走真实出单流程：生成某月结算单，返回某商户的结算单 id。 */
    protected long generateFor(long merchantId, String month) throws Exception {
        data(post("/api/v1/admin/settle/generate", Map.of("month", month, "requestId", "req-gen-" + UUID.randomUUID()),
                adminLogin("fin01")));
        return jdbc.queryForObject("SELECT id FROM t_settle_statement WHERE merchant_id = ? AND settle_month = ?",
                Long.class, merchantId, month);
    }

    // ------------------------------------------------------------------ 登录态

    /** 景区管理员 token（role=2）。accountId 取 9000 + merchantId，避免与真实账号混淆。 */
    protected String managerToken(long merchantId) {
        return verifyToken(9000 + merchantId, merchantId, 2);
    }

    /** 检票员 token（role=1）。 */
    protected String ticketToken(long merchantId) {
        return verifyToken(9500 + merchantId, merchantId, 1);
    }

    /**
     * ParamService 带 60 秒缓存：测试事务回滚不会让缓存失效，某个用例改过参数后，
     * 下一个用例可能读到已被回滚的旧缓存值。每个用例结束后清一次缓存。
     */
    @org.junit.jupiter.api.AfterEach
    void clearParamCache() {
        paramService.listAll();
    }
}
