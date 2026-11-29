package cn.yqcard.settle.service;

import cn.yqcard.common.Yq;
import cn.yqcard.platform.param.ParamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * 结算定时任务的可调用逻辑（文档 5.11）。{@code @Scheduled} 方法只负责按点调用这里。
 *
 * <ul>
 *   <li>每月 settle.generate_day 日 02:00：出上月结算单（草稿）；</li>
 *   <li>每月 settle.remind_day 日 10:00：仍为「待确认」的结算单短信提醒景区；</li>
 *   <li>每日 02:00：「待确认」且已过确认截止日 → 已确认（confirm_type=2）。</li>
 * </ul>
 * 出单日与提醒日是全局参数，所以调度器在参数取值范围内的每一天都触发，由这里判断是否到了配置的那一天。
 */
@Service
public class SettleJobService {

    private static final Logger log = LoggerFactory.getLogger(SettleJobService.class);

    private final SettleStatementService statements;
    private final ParamService paramService;

    public SettleJobService(SettleStatementService statements, ParamService paramService) {
        this.statements = statements;
        this.paramService = paramService;
    }

    /** 今天是否结算出单日；是则出上月结算单并返回 true。 */
    public boolean generateLastMonthIfDue(LocalDate today) {
        if (today.getDayOfMonth() != paramService.getInt("settle.generate_day")) {
            return false;
        }
        String month = YearMonth.from(today).minusMonths(1).toString();
        log.info("结算出单任务开始 month={} date={}", month, today);
        int generated = statements.generate(month);
        log.info("结算出单任务结束 month={} generated={}", month, generated);
        return true;
    }

    /** 今天是否确认提醒日；是则提醒并返回 true。 */
    public boolean remindIfDue(LocalDate today) {
        if (today.getDayOfMonth() != paramService.getInt("settle.remind_day")) {
            return false;
        }
        int reminded = statements.remindPending(today);
        log.info("结算确认提醒任务 reminded={}", reminded);
        return true;
    }

    /** 每日逾期默认确认，返回处理条数。 */
    public int confirmOverdue() {
        LocalDate today = Yq.today();
        int count = statements.confirmOverdue(today);
        if (count > 0) {
            log.info("逾期默认确认任务 date={} confirmed={}", today, count);
        }
        return count;
    }
}
