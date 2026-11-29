package cn.yqcard.platform.dashboard;

import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.settle.SettleConsts;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.mapper.SettleStatementMapper;
import cn.yqcard.settle.service.SettleCapCalculator;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 工作台（文档 4.4 B1 简版看板，接口 #50）：只读统计。
 * 其它模块的表（卡、核销记录、持卡人、订单）只用 JdbcTemplate 查询，不写。
 */
@Service
public class DashboardService {

    private static final Pattern MONTH_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final int SCALE = 2;

    private final JdbcTemplate jdbc;
    private final ParamService paramService;
    private final SettleStatementMapper statementMapper;
    private final SettleCapCalculator capCalculator;

    public DashboardService(JdbcTemplate jdbc, ParamService paramService, SettleStatementMapper statementMapper,
                            SettleCapCalculator capCalculator) {
        this.jdbc = jdbc;
        this.paramService = paramService;
        this.statementMapper = statementMapper;
        this.capCalculator = capCalculator;
    }

    public DashboardVo dashboard(String month) {
        YearMonth ym = parseMonth(month);
        LocalDateRange range = new LocalDateRange(ym.atDay(1), ym.atEndOfMonth());

        long soldCards = count("SELECT COUNT(*) FROM t_card", null);
        long verifiedCards = count("SELECT COUNT(*) FROM t_card WHERE verify_count > 0", null);
        BigDecimal verifyRate = soldCards == 0 ? ZERO
                : BigDecimal.valueOf(verifiedCards * 100.0 / soldCards).setScale(SCALE, RoundingMode.HALF_UP);
        long monthVerify = count("SELECT COUNT(*) FROM t_verify_record WHERE status = 1 AND verify_date BETWEEN ? AND ?",
                range.first, range.last);
        long pendingStatements = count("SELECT COUNT(DISTINCT r.merchant_id) FROM t_verify_record r"
                        + " LEFT JOIN t_settle_statement s ON s.merchant_id = r.merchant_id AND s.settle_month = ?"
                        + " WHERE r.status = 1 AND r.settle_exclude = 0 AND r.statement_id IS NULL AND r.verify_date BETWEEN ? AND ?",
                ym.toString(), range.first, range.last);
        DashboardVo.Kpi kpi = new DashboardVo.Kpi(soldCards, verifiedCards, verifyRate, monthVerify, pendingStatements);

        List<DashboardVo.ChannelProgress> channelProgress = channelProgress();
        List<DashboardVo.Todo> todos = todos(ym);
        List<DashboardVo.MerchantRank> merchantRank = merchantRank(ym, range);
        return new DashboardVo(ym.toString(), kpi, channelProgress, todos, merchantRank);
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) {
            return YearMonth.from(Yq.today());
        }
        if (!MONTH_PATTERN.matcher(month.trim()).matches()) {
            throw BizException.param("month 格式应为 yyyy-MM");
        }
        return YearMonth.parse(month.trim());
    }

    private record LocalDateRange(java.time.LocalDate first, java.time.LocalDate last) {
    }

    private long count(String sql, Object... args) {
        Long value = args == null || args.length == 0
                ? jdbc.queryForObject(sql, Long.class)
                : jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    /** 渠道进度：目标取参数 target.cards.union / citizen / student（1 工会 2 市民 3 学生）。 */
    private List<DashboardVo.ChannelProgress> channelProgress() {
        Map<Integer, Long> actual = new LinkedHashMap<>();
        jdbc.queryForList("SELECT channel_type, COUNT(*) AS cnt FROM t_card GROUP BY channel_type").forEach(row ->
                actual.put(((Number) row.get("channel_type")).intValue(), ((Number) row.get("cnt")).longValue()));
        List<DashboardVo.ChannelProgress> result = new ArrayList<>();
        result.add(progress(1, "工会", actual.getOrDefault(1, 0L), paramService.getLong("target.cards.union")));
        result.add(progress(2, "市民", actual.getOrDefault(2, 0L), paramService.getLong("target.cards.citizen")));
        result.add(progress(3, "学生", actual.getOrDefault(3, 0L), paramService.getLong("target.cards.student")));
        return result;
    }

    private static DashboardVo.ChannelProgress progress(int channelType, String name, long actual, long target) {
        BigDecimal rate = target <= 0 ? ZERO
                : BigDecimal.valueOf(actual * 100.0 / target).setScale(SCALE, RoundingMode.HALF_UP);
        return new DashboardVo.ChannelProgress(channelType, name, actual, target, rate);
    }

    /** 待办：待审学生证、异常实名待处理、已支付未开卡、待财务确认核减的结算单、有异议待复核。 */
    private List<DashboardVo.Todo> todos(YearMonth ym) {
        List<DashboardVo.Todo> todos = new ArrayList<>();
        todos.add(new DashboardVo.Todo("student_verify", "待审学生证",
                count("SELECT COUNT(*) FROM t_card_holder WHERE verify_status = 0"), "/holders/verify?verifyStatus=0"));
        // 异常实名 = 撤回授权或申请删除的持卡人，需运营按隐私流程处理
        todos.add(new DashboardVo.Todo("abnormal_holder", "异常实名待处理",
                count("SELECT COUNT(*) FROM t_card_holder WHERE delete_status = 1 OR auth_status = 0"),
                "/holders/verify?tab=abnormal"));
        todos.add(new DashboardVo.Todo("paid_not_opened", "已支付未开卡",
                count("SELECT COUNT(*) FROM t_order o WHERE o.status = 1 AND o.biz_type = 1"
                        + " AND NOT EXISTS (SELECT 1 FROM t_card c WHERE c.order_id = o.id)"),
                "/orders?todo=paid-not-opened"));
        todos.add(new DashboardVo.Todo("cap_confirm", "待财务确认核减的结算单",
                count("SELECT COUNT(*) FROM t_settle_statement WHERE status = ? AND settle_month <= ?",
                        SettleConsts.STATUS_DRAFT, ym.toString()),
                "/settle?status=0"));
        todos.add(new DashboardVo.Todo("objection", "有异议待复核",
                count("SELECT COUNT(*) FROM t_settle_statement WHERE status = ?", SettleConsts.STATUS_OBJECTION),
                "/settle?status=4"));
        return todos;
    }

    /** 景区核销排行：已出单取结算单；未出单按本月有效核销试算，封顶核减取建议核减额。 */
    private List<DashboardVo.MerchantRank> merchantRank(YearMonth ym, LocalDateRange range) {
        Map<Long, SettleStatementEntity> statements = new LinkedHashMap<>();
        for (SettleStatementEntity st : statementMapper.selectList(new LambdaQueryWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getSettleMonth, ym.toString()))) {
            statements.put(st.getMerchantId(), st);
        }
        Map<Long, BigDecimal> unitPrices = new LinkedHashMap<>();
        jdbc.queryForList("SELECT merchant_id, settle_price FROM t_benefit WHERE product_id = 1 AND status = 1")
                .forEach(row -> unitPrices.put(((Number) row.get("merchant_id")).longValue(),
                        new BigDecimal(String.valueOf(row.get("settle_price")))));
        SettleCapCalculator.CapResult cap = capCalculator.compute(ym);

        Map<Long, DashboardVo.MerchantRank> ranks = new LinkedHashMap<>();
        for (SettleStatementEntity st : statements.values()) {
            ranks.put(st.getMerchantId(), new DashboardVo.MerchantRank(st.getMerchantId(), st.getMerchantName(),
                    st.getVerifyCount() == null ? 0 : st.getVerifyCount(), st.getUnitPrice(), st.getCountAmount(),
                    st.getAdjustAmount(), st.getCapDeduction(), st.getPayableAmount(), st.getStatus()));
        }
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT r.merchant_id, r.merchant_name, COUNT(*) AS cnt, SUM(r.settle_price) AS amt FROM t_verify_record r"
                        + " WHERE r.status = 1 AND r.settle_exclude = 0 AND r.verify_date BETWEEN ? AND ?"
                        + " GROUP BY r.merchant_id, r.merchant_name ORDER BY cnt DESC", range.first, range.last)) {
            long merchantId = ((Number) row.get("merchant_id")).longValue();
            if (ranks.containsKey(merchantId)) {
                continue;
            }
            long cnt = ((Number) row.get("cnt")).longValue();
            BigDecimal amount = new BigDecimal(String.valueOf(row.get("amt"))).setScale(SCALE, RoundingMode.HALF_UP);
            BigDecimal capDeduction = cap.merchantDeduction(merchantId).negate();
            ranks.put(merchantId, new DashboardVo.MerchantRank(merchantId, (String) row.get("merchant_name"), cnt,
                    unitPrices.getOrDefault(merchantId, ZERO), amount, ZERO, capDeduction, amount.add(capDeduction), null));
        }
        List<DashboardVo.MerchantRank> result = new ArrayList<>(ranks.values());
        result.sort((a, b) -> Long.compare(b.verifyCount(), a.verifyCount()));
        return result;
    }
}
