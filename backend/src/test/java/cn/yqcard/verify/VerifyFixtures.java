package cn.yqcard.verify;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 核销域测试辅助（静态方法，不入 Spring 容器）。测试类继承 {@link VerifyTestBase} 后直接调用；
 * 子包（controller / service）里的测试也能用，所以是 public。
 */
public final class VerifyFixtures {
    private VerifyFixtures() {
    }

    /**
     * 动态码用例依赖「当前时间片」：若马上要跨片（剩余不足 3 秒），等到下一片开始再继续，避免测试中途换片。
     */
    public static void awaitFreshSlice(long ttlSeconds) throws InterruptedException {
        long into = cn.yqcard.common.Yq.epochSecond() % ttlSeconds;
        if (ttlSeconds - into <= 3) {
            Thread.sleep((ttlSeconds - into + 1) * 1000L);
        }
    }

    /** 把 Runnable 包成可抛异常的 Callable，方便在 inNewTransaction 里做清理。 */
    public static java.util.concurrent.Callable<Void> asCallable(Runnable runnable) {
        return () -> {
            runnable.run();
            return null;
        };
    }

    /** t_audit_log 里某动作对某对象的记录数。 */
    public static int auditCount(JdbcTemplate jdbc, String action, Object targetId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = ? AND target_id = ?",
                Integer.class, action, String.valueOf(targetId));
    }

    /**
     * 直接写一条 t_verify_record（必填列齐全），返回 id。
     *
     * @param verifyTime 核销时间
     * @param status     1 有效 2 已撤销
     * @param activeDate 有效记录 = verify_date，已撤销 = null
     */
    public static long insertRecord(JdbcTemplate jdbc, long cardId, String cardNo, long merchantId, String merchantName,
                                    long accountId, LocalDateTime verifyTime, int verifyType, int status,
                                    LocalDate activeDate, String settlePrice) {
        String requestId = UUID.randomUUID().toString();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO t_verify_record (card_id, card_no, holder_mask,"
                    + " merchant_id, merchant_name, account_id, verify_time, verify_date, verify_type, code_slice,"
                    + " request_id, status, active_date, settle_price, settle_exclude, settle_status, create_time)"
                    + " VALUES (?, ?, '张 *', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?)", Statement.RETURN_GENERATED_KEYS);
            Object[] args = {cardId, cardNo, merchantId, merchantName, accountId, Timestamp.valueOf(verifyTime),
                    verifyTime.toLocalDate(), verifyType, verifyType == 1 ? 1L : null, requestId, status,
                    activeDate, settlePrice, Timestamp.valueOf(verifyTime)};
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("no generated key for t_verify_record");
        }
        return key.longValue();
    }

    /** 持卡人 token（{@code userToken(code)}）对应的 openid：脚手架登录把 code 里的非字母数字去掉再拼 mock_。 */
    public static String userOpenid(String code) {
        return "mock_mock" + code;
    }

    private static boolean lowAccountIdsBurned = false;

    /**
     * 核销端账号 id 从 1 自增；脚手架 SecurityFlowTest 直接签发 id=1 / 2 / 7、tv=0 的核销端 token。
     * 「改密 / 停用 / 重置」会把 token 版本登记为失效（进程内，测试回滚不掉），一旦撞上低号会让那个测试误判 2001。
     * 所以会 bump 的测试类先把低号消耗掉：InnoDB 的自增计数不随事务回滚，插在这里的占位行会被回滚掉、号段却留下。
     */
    public static synchronized void burnLowAccountIds(JdbcTemplate jdbc) {
        if (lowAccountIdsBurned) {
            return;
        }
        long seq = System.nanoTime();
        for (int i = 0; i < 64; i++) {
            jdbc.update("INSERT INTO t_verify_account (account, pwd_hash, real_name, merchant_id, role, status,"
                    + " pwd_changed, token_version, fail_count) VALUES (?, 'x', '占位', 1, 1, 1, 1, 0, 0)",
                    "burn" + i + "_" + seq);
        }
        lowAccountIdsBurned = true;
    }

    /** 有效记录（active_date = verify_date），单价 25.00。 */
    public static long insertActiveRecord(JdbcTemplate jdbc, long cardId, String cardNo, long merchantId,
                                          String merchantName, long accountId, LocalDateTime verifyTime,
                                          int verifyType) {
        return insertRecord(jdbc, cardId, cardNo, merchantId, merchantName, accountId, verifyTime, verifyType,
                VerifyTypes.RECORD_ACTIVE, verifyTime.toLocalDate(), "25.00");
    }
}
