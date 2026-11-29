package cn.yqcard.settle.job;

import cn.yqcard.common.Yq;
import cn.yqcard.settle.service.SettleJobService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 结算定时任务（文档 5.11）。出单日 / 提醒日是全局参数（取值范围 1~5 / 1~15），
 * 调度器在范围内每天都触发，由 {@link SettleJobService} 判断是否为配置的那一天。
 */
@Component
public class SettleJobs {

    private final SettleJobService settleJobService;

    public SettleJobs(SettleJobService settleJobService) {
        this.settleJobService = settleJobService;
    }

    /** 每月 settle.generate_day 日 02:00：出上月结算单。 */
    @Scheduled(cron = "0 0 2 1-5 * ?")
    public void generateLastMonth() {
        settleJobService.generateLastMonthIfDue(Yq.today());
    }

    /** 每月 settle.remind_day 日 10:00：结算确认提醒。 */
    @Scheduled(cron = "0 0 10 1-15 * ?")
    public void remindPending() {
        settleJobService.remindIfDue(Yq.today());
    }

    /** 每日 02:00：逾期默认确认。 */
    @Scheduled(cron = "0 0 2 * * ?")
    public void confirmOverdue() {
        settleJobService.confirmOverdue();
    }
}
