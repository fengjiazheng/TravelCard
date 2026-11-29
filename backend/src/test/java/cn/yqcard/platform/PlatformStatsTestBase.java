package cn.yqcard.platform;

import cn.yqcard.test.IntegrationTestBase;
import cn.yqcard.trade.TradeCardCommittedDataCleaner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * platform 侧只读统计类接口（工作台、审计日志）的测试基类。
 *
 * <p>这些用例直接断言「全库的卡 / 订单 / 审计恰好等于我种下的数」，而合并后的全量测试里，trade / card 模块
 * 会用真实提交的事务造订单、卡和审计（它们自己的测试类前后由 {@link TradeCardCommittedDataCleaner} 清理）。
 * 为了不依赖测试执行顺序，本基类在每个测试类开始前和结束后各清一次这类已提交数据。
 * 种子数据（产品、价格规则、景区、权益、参数、后台账号及其启动审计）不在清理范围内。
 */
@TestExecutionListeners(mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS,
        listeners = PlatformStatsTestBase.Sweep.class)
public abstract class PlatformStatsTestBase extends IntegrationTestBase {

    /** 清掉 trade / card 已提交的业务数据和审计；调用方负责事务。 */
    static void sweep(JdbcTemplate jdbc) {
        TradeCardCommittedDataCleaner.sweep(jdbc);
        jdbc.update("DELETE FROM t_audit_log WHERE target_type <> 'admin_user'");
    }

    /** 类开始前清一次，类结束后再清一次（本基类的用例都是回滚事务，结束后只是兜底）。 */
    static class Sweep implements TestExecutionListener {
        @Override
        public void beforeTestClass(TestContext testContext) {
            sweepInNewTransaction(testContext);
        }

        @Override
        public void afterTestClass(TestContext testContext) {
            sweepInNewTransaction(testContext);
        }

        private static void sweepInNewTransaction(TestContext testContext) {
            ConfigurableApplicationContext context = (ConfigurableApplicationContext) testContext.getApplicationContext();
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            tx.executeWithoutResult(status -> sweep(jdbc));
        }
    }
}
