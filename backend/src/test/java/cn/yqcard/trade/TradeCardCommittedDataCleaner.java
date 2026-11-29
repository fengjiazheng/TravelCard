package cn.yqcard.trade;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 清掉 trade / card 测试「已提交」的数据。
 *
 * <p>支付成功事件在事务提交后才发布，所以下单、支付、补差价、续费、退款、定时任务这些用例都把造数放进
 * {@code inNewTransaction}（真实提交、不随测试回滚）。各用例靠唯一用户名互不干扰，但订单、卡、实名人、审计、通知
 * 会一直留在测试库里；合并后的全量测试里，别的模块按全库计数断言（工作台 KPI、审计日志分页）就会被干扰。
 * 本类在每个测试类跑完后（所有测试事务已回滚）整体清一遍。
 *
 * <p>只删测试造的数据：初始化数据里没有 {@code t_user} 行，测试用户的 openid 都是 {@code mock_mock…}，
 * 所以按「订单 → 卡 → 实名人 → 用户」的链路删除，不会碰到种子数据（产品、价格规则、景区、权益、参数、后台账号）。
 */
public class TradeCardCommittedDataCleaner implements TestExecutionListener {

    /** 删除语句本身；调用方负责事务（必须在测试事务之外提交）。platform 的只读统计测试也会调用。 */
    public static void sweep(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM t_notify_log WHERE biz_type IN ('order', 'card', 'card_holder', 'refund')");
        jdbc.update("DELETE FROM t_audit_log WHERE target_type IN ('order', 'card', 'card_holder')");
        jdbc.update("DELETE FROM t_sms_code");
        jdbc.update("DELETE FROM t_order_ext WHERE order_id IN (SELECT id FROM t_order)");
        jdbc.update("DELETE FROM t_card WHERE order_id IS NOT NULL OR holder_id IS NOT NULL");
        jdbc.update("DELETE FROM t_card_holder");
        jdbc.update("DELETE FROM t_order");
        jdbc.update("DELETE FROM t_user");
    }

    @Override
    public void beforeTestClass(TestContext testContext) {
        sweepInNewTransaction(testContext);
    }

    @Override
    public void afterTestClass(TestContext testContext) {
        sweepInNewTransaction(testContext);
    }

    /** 类开始前清一次（兜住上次进程崩溃留下的数据；此时还没有测试事务，不会撞锁），类结束后再清一次。 */
    private static void sweepInNewTransaction(TestContext testContext) {
        ConfigurableApplicationContext context = (ConfigurableApplicationContext) testContext.getApplicationContext();
        JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
        TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> sweep(jdbc));
    }
}
