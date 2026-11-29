package cn.yqcard.verify.service;

import cn.yqcard.framework.config.JacksonAndAsyncConfig;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import cn.yqcard.verify.support.CardAccess;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * 核销后的通知与告警（开发文档 5.10、5.11 运营告警）。不阻断主流程：
 * 事务提交后用 taskExecutor 异步执行（没有事务时立即），任何异常只记日志。
 *
 * <ul>
 *   <li>订阅消息「入园核销通知」：景区、时间、累计次数；持卡人绑定了 openid 才发；</li>
 *   <li>刷单告警：同账号最近 60 秒内有效核销数超过 verify.alert_per_minute → 运营告警。</li>
 * </ul>
 */
@Service
public class VerifyNotifier {
    private static final Logger log = LoggerFactory.getLogger(VerifyNotifier.class);
    static final String SCENE_VERIFY_SUCCESS = "verify_success";
    static final String ALERT_BURST = "verify_burst";
    private static final Duration BURST_WINDOW = Duration.ofSeconds(60);

    private final NotifyService notifyService;
    private final CardAccess cardAccess;
    private final VerifyRecordMapper recordMapper;
    private final ParamService paramService;
    private final Executor executor;

    public VerifyNotifier(NotifyService notifyService, CardAccess cardAccess, VerifyRecordMapper recordMapper,
                          ParamService paramService, @Qualifier("taskExecutor") Executor executor) {
        this.notifyService = notifyService;
        this.cardAccess = cardAccess;
        this.recordMapper = recordMapper;
        this.paramService = paramService;
        this.executor = executor;
    }

    /** 核销记录写入后调用；事务回滚时不会发送。 */
    public void afterVerify(VerifyRecordEntity record, Long holderId, String account, int verifyCount) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(record, holderId, account, verifyCount);
                }
            });
        } else {
            submit(record, holderId, account, verifyCount);
        }
    }

    private void submit(VerifyRecordEntity record, Long holderId, String account, int verifyCount) {
        executor.execute(() -> {
            try {
                sendSubscribe(record, holderId, verifyCount);
            } catch (RuntimeException e) {
                log.warn("核销通知发送失败 recordId={}：{}", record.getId(), e.getMessage());
            }
            try {
                checkBurst(record, account);
            } catch (RuntimeException e) {
                log.warn("刷单告警检查失败 recordId={}：{}", record.getId(), e.getMessage());
            }
        });
    }

    private void sendSubscribe(VerifyRecordEntity record, Long holderId, int verifyCount) {
        Optional<String> openid = cardAccess.holderOpenid(holderId);
        if (openid.isEmpty()) {
            return;
        }
        notifyService.subscribe(SCENE_VERIFY_SUCCESS, openid.get(), "入园核销通知",
                NotifyService.params(
                        "merchantName", record.getMerchantName(),
                        "verifyTime", record.getVerifyTime().format(JacksonAndAsyncConfig.DATE_TIME),
                        "verifyCount", verifyCount),
                "verify_record", String.valueOf(record.getId()));
    }

    private void checkBurst(VerifyRecordEntity record, String account) {
        LocalDateTime since = LocalDateTime.now().minus(BURST_WINDOW);
        Long count = recordMapper.selectCount(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getAccountId, record.getAccountId())
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)
                .ge(VerifyRecordEntity::getVerifyTime, since));
        long n = count == null ? 0 : count;
        if (n > paramService.getInt("verify.alert_per_minute")) {
            notifyService.alert(ALERT_BURST, "账号 " + (account == null ? "后台补录" : account) + " 1 分钟内核销 " + n + " 笔");
        }
    }
}
