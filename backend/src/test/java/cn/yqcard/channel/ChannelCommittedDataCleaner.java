package cn.yqcard.channel;

import cn.yqcard.framework.config.YqProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

/**
 * 清掉「已提交」的渠道测试数据：名单导入逐行 REQUIRES_NEW 开出的卡 / 实名人、提交出去的团购单与单位、相关审计与通知、
 * 落盘的名单错误文件。让测试库在每个测试类跑完后都是干净的——合并后的全量测试里别的模块不会被这些行干扰。
 *
 * <p>两处使用：{@link ChannelTestBase} 的 @BeforeEach（在事务外提交一笔清理，兜住上次进程崩溃留下的数据），
 * 以及 afterTestClass（最后一个测试事务回滚之后执行，不会撞上未提交行的锁）。
 */
public class ChannelCommittedDataCleaner implements TestExecutionListener {

    /** 删除语句本身；调用方负责事务（必须在测试事务之外提交）。 */
    static void sweep(JdbcTemplate jdbc, YqProperties properties) {
        jdbc.update("DELETE FROM t_card WHERE channel_order_id IS NOT NULL");
        jdbc.update("DELETE h FROM t_card_holder h WHERE NOT EXISTS (SELECT 1 FROM t_card c WHERE c.holder_id = h.id)");
        jdbc.update("DELETE FROM t_redeem_code");
        jdbc.update("DELETE FROM t_channel_order");
        jdbc.update("DELETE FROM t_channel");
        jdbc.update("DELETE FROM t_audit_log WHERE target_type IN ('channel', 'channel_order', 'redeem_code')");
        jdbc.update("DELETE FROM t_notify_log WHERE scene IN ('redeem_exported', 'batch_open_failed', 'job_failed')");
        Path errorDir = Paths.get(properties.getUpload().getDir(), "roster-errors");
        if (Files.isDirectory(errorDir)) {
            try (Stream<Path> files = Files.list(errorDir)) {
                files.filter(p -> p.toString().endsWith(".xlsx")).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    @Override
    public void afterTestClass(TestContext testContext) {
        ConfigurableApplicationContext context = (ConfigurableApplicationContext) testContext.getApplicationContext();
        JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
        YqProperties properties = context.getBean(YqProperties.class);
        TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> sweep(jdbc, properties));
    }
}
