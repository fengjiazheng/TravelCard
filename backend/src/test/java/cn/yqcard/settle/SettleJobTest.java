package cn.yqcard.settle;

import cn.yqcard.common.Yq;
import cn.yqcard.settle.job.SettleJobs;
import cn.yqcard.settle.service.SettleJobService;
import cn.yqcard.settle.service.SettleStatementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 结算定时任务（文档 5.11；必测用例 #26）：出上月结算单、确认提醒（按「结算单 + 提醒日」去重）、逾期默认确认。
 * 任务逻辑都在可直接调用的 Service 方法里，这里直接调用并传日期。
 */
class SettleJobTest extends SettleTestSupport {

    @Autowired
    private SettleJobService settleJobService;

    @Autowired
    private SettleStatementService statements;

    @Autowired
    private SettleJobs settleJobs;

    /** 直接改参数值并清缓存（任务日要在取值范围之外也能指定，所以不走 ParamService.update）。 */
    private void setParam(String key, String value) {
        jdbc.update("UPDATE t_sys_param SET param_value = ? WHERE param_key = ?", value, key);
        paramService.listAll();
    }

    /** 每月 settle.generate_day 日出上月结算单；其它日期不执行。 */
    @Test
    void generateLastMonthRunsOnlyOnGenerateDay() {
        setParam("settle.generate_day", String.valueOf(Yq.today().getDayOfMonth()));
        seedVerifyRecord(seedCard(), M_NIANGZIGUAN, lastMonthDay(5, 9), "25.00");

        // 不是出单日（明天）：不执行
        assertThat(settleJobService.generateLastMonthIfDue(Yq.today().plusDays(1))).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_settle_statement", Integer.class)).isZero();

        assertThat(settleJobService.generateLastMonthIfDue(Yq.today())).isTrue();
        Map<String, Object> row = statementRow(jdbc.queryForObject(
                "SELECT id FROM t_settle_statement WHERE merchant_id = ? AND settle_month = ?", Long.class,
                M_NIANGZIGUAN, lastMonthStr()));
        assertThat(row.get("status")).isEqualTo(0);
        assertThat(row.get("verify_count")).isEqualTo(1);
        // 幂等：同一天再跑一次不重复出单
        assertThat(settleJobService.generateLastMonthIfDue(Yq.today())).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_settle_statement", Integer.class)).isEqualTo(1);
        assertThat(auditLogs("statement_generate").stream().filter(a -> "settle_month".equals(a.get("target_type")))
                .count()).isEqualTo(2);
        // 调度器只负责按点调用，方法存在即可
        assertThat(settleJobs).isNotNull();
    }

    /** 必测用例 #26：过确认截止日仍未确认也未提异议 → 自动置为已确认（confirm_type=2），写审计；可重跑。 */
    @Test
    void overduePendingStatementsAreConfirmedBySystem() {
        long overdue = seedStatement(M_NIANGZIGUAN, lastMonthStr(), 1, "25.00");
        setDeadline(overdue, Yq.today().minusDays(1));
        long dueToday = seedStatement(M_CANGSHAN, lastMonthStr(), 1, "25.00");
        setDeadline(dueToday, Yq.today());
        long future = seedStatement(M_GUANSHAN, lastMonthStr(), 1, "18.00");
        setDeadline(future, Yq.today().plusDays(2));
        long objection = seedStatement(4L, lastMonthStr(), 4, "18.00");
        setDeadline(objection, Yq.today().minusDays(3));
        long draft = seedStatement(5L, lastMonthStr(), 0, "18.00");
        setDeadline(draft, Yq.today().minusDays(3));

        int count = statements.confirmOverdue(Yq.today());

        assertThat(count).isEqualTo(1);
        Map<String, Object> row = statementRow(overdue);
        assertThat(row.get("status")).isEqualTo(2);
        assertThat(row.get("confirm_type")).isEqualTo(2);
        assertThat(row.get("confirm_time")).isNotNull();
        assertThat(statementRow(dueToday).get("status")).isEqualTo(1);
        assertThat(statementRow(future).get("status")).isEqualTo(1);
        assertThat(statementRow(objection).get("status")).isEqualTo(4);
        assertThat(statementRow(draft).get("status")).isEqualTo(0);

        List<Map<String, Object>> audits = auditLogs("auto_confirm");
        assertThat(audits).hasSize(1);
        assertThat(((Number) audits.get(0).get("operator_type")).intValue()).isEqualTo(3);
        assertThat(audits.get(0).get("operator_name")).isEqualTo("system");
        assertThat(audits.get(0).get("target_id")).isEqualTo(String.valueOf(overdue));
        assertThat(audits.get(0).get("summary").toString()).contains("逾期默认确认").contains(M_NIANGZIGUAN_NAME);

        // 状态条件即幂等：再跑一次不再处理
        assertThat(statements.confirmOverdue(Yq.today())).isZero();
        assertThat(settleJobService.confirmOverdue()).isZero();
    }

    /** 每月 settle.remind_day 日 10:00 提醒仍待确认的景区，按「结算单 + 提醒日」去重。 */
    @Test
    void remindPendingSendsOncePerStatementPerDay() {
        setParam("settle.remind_day", String.valueOf(Yq.today().getDayOfMonth()));
        // 次月 10 日在「今天」之前，待确认的单要给一个未来的截止日
        long pending = seedStatement(M_NIANGZIGUAN, lastMonthStr(), 1, "25.00");
        setDeadline(pending, Yq.today().plusDays(5));
        long pending2 = seedStatement(M_CANGSHAN, lastMonthStr(), 1, "25.00");
        setDeadline(pending2, Yq.today().plusDays(3));
        long overdue = seedStatement(M_GUANSHAN, lastMonthStr(), 1, "18.00");
        setDeadline(overdue, Yq.today().minusDays(1));

        // 不是提醒日（明天）：不执行
        assertThat(settleJobService.remindIfDue(Yq.today().plusDays(1))).isFalse();
        assertThat(notifyLogs("settle_remind")).isEmpty();

        assertThat(settleJobService.remindIfDue(Yq.today())).isTrue();
        List<Map<String, Object>> notes = notifyLogs("settle_remind");
        assertThat(notes).hasSize(2);
        assertThat(notes.stream().map(n -> n.get("biz_id")).toList())
                .containsExactlyInAnyOrder(String.valueOf(pending), String.valueOf(pending2));
        assertThat(notes.get(0).get("content").toString()).contains("尚待确认").contains("/settle/");
        // 已过截止日的待确认单不提醒（等 02:00 的逾期默认确认处理）
        assertThat(notes.stream().noneMatch(n -> String.valueOf(overdue).equals(n.get("biz_id")))).isTrue();

        // 同一天再跑：去重
        settleJobService.remindIfDue(Yq.today());
        assertThat(notifyLogs("settle_remind")).hasSize(2);
    }
}
