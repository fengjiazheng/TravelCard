package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.BenefitEntity;
import cn.yqcard.verify.entity.VerifyAccountEntity;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.BenefitMapper;
import cn.yqcard.verify.mapper.VerifyAccountMapper;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import cn.yqcard.verify.vo.VerifyRecordVos.CardRecordPageVo;
import cn.yqcard.verify.vo.VerifyRecordVos.CardRecordSummaryVo;
import cn.yqcard.verify.vo.VerifyRecordVos.CardRecordVo;
import cn.yqcard.verify.vo.VerifyRecordVos.TodayRecordVo;
import cn.yqcard.verify.vo.VerifyRecordVos.VerifyRecordAdminVo;
import cn.yqcard.verify.vo.VerifyRecordVos.VerifyStatsVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 核销记录的「查、撤、统计、复核」（开发文档 4.2 V5 / V6、4.4 B8、5.6、5.9.5、7.2.1 #15、7.2.2 #28~#30、7.2.4 #76 #77）。
 *
 * <p>核销记录永不物理删除：撤销、不计费都只改状态。撤销释放唯一索引占位（active_date 置 NULL），verify_date 保留。
 */
@Service
public class VerifyRecordService {
    /** 后台补录记录 account_id = 0 时的核销员展示名。 */
    static final String SUPPLEMENT_OPERATOR = "后台补录";
    private static final DateTimeFormatter MONTH_DAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FLEXIBLE = new DateTimeFormatterBuilder()
            .appendOptional(MONTH_DAY_TIME)
            .appendOptional(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            .toFormatter();

    private final VerifyRecordMapper recordMapper;
    private final VerifyAccountMapper accountMapper;
    private final BenefitMapper benefitMapper;
    private final CardSpi cardSpi;
    private final ParamService paramService;
    private final AuditLogService auditLog;
    private final VerifyEligibilityChecker eligibility;

    /** #76 后台筛选条件（全部可选）。时间为 yyyy-MM-dd HH:mm:ss 或 ISO，也接受纯日期。 */
    public record AdminRecordQuery(Long merchantId, String cardNoTail, Integer verifyType, Integer status,
                                   Integer settleExclude, Long accountId, String startTime, String endTime,
                                   Long pageNo, Long pageSize) {
    }

    public VerifyRecordService(VerifyRecordMapper recordMapper, VerifyAccountMapper accountMapper,
                               BenefitMapper benefitMapper, CardSpi cardSpi, ParamService paramService,
                               AuditLogService auditLog, VerifyEligibilityChecker eligibility) {
        this.recordMapper = recordMapper;
        this.accountMapper = accountMapper;
        this.benefitMapper = benefitMapper;
        this.cardSpi = cardSpi;
        this.paramService = paramService;
        this.auditLog = auditLog;
        this.eligibility = eligibility;
    }

    // ---------- 撤销 #28 ----------

    /**
     * 撤销本人、时限内（verify.cancel_minutes 分钟）的有效记录；补录记录不能在这里撤销。
     * 置 status=2、active_date=NULL、卡次数 −1，写审计。
     *
     * @return 被撤销的记录 id
     */
    @Transactional
    public long cancel(VerifyPrincipal principal, long recordId, String reason, String remark, String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw BizException.param("requestId 不能为空");
        }
        if (reason == null || !VerifyTypes.CANCEL_REASONS.contains(reason.trim())) {
            throw BizException.param("撤销原因只能是：误扫 / 未入园 / 设备故障");
        }
        VerifyRecordEntity record = recordMapper.selectById(recordId);
        if (record == null) {
            throw BizException.param("记录不存在");
        }
        if (record.getMerchantId() != principal.merchantId()) {
            throw BizException.param("只能撤销本景区的记录");
        }
        if (record.getVerifyType() != null && record.getVerifyType() == VerifyTypes.TYPE_SUPPLEMENT) {
            throw BizException.param("补录记录请在后台逐笔复核处理");
        }
        if (record.getAccountId() == null || record.getAccountId() != principal.accountId()) {
            throw BizException.param("只能撤销本人操作的记录");
        }
        if (record.getStatus() != null && record.getStatus() == VerifyTypes.RECORD_CANCELLED) {
            throw BizException.param("该记录已撤销");
        }
        int minutes = paramService.getInt("verify.cancel_minutes");
        if (record.getVerifyTime() == null || Duration.between(record.getVerifyTime(), Yq.now()).toSeconds() > minutes * 60L) {
            throw BizException.param("已超过 " + minutes + " 分钟，请联系运营处理");
        }

        String cancelReason = remark == null || remark.isBlank() ? reason.trim() : reason.trim() + "；" + remark.trim();
        LocalDateTime now = Yq.now();
        recordMapper.update(null, new LambdaUpdateWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getId, recordId)
                .set(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_CANCELLED)
                .set(VerifyRecordEntity::getCancelTime, now)
                .set(VerifyRecordEntity::getCancelReason, cancelReason)
                // 释放唯一索引占位（updateById 不会写 null，必须用 wrapper）
                .set(VerifyRecordEntity::getActiveDate, null));
        cardSpi.onVerifyCancelled(record.getCardId());
        auditLog.log("cancel", "verify_record", recordId,
                Map.of("status", VerifyTypes.RECORD_ACTIVE, "verifyTime", String.valueOf(record.getVerifyTime())),
                Map.of("status", VerifyTypes.RECORD_CANCELLED, "cancelReason", cancelReason),
                "撤销核销：" + reason.trim());
        return recordId;
    }

    /** 记录是否还在撤销时限内（核销端展示 canCancel 用）。 */
    public boolean withinCancelWindow(LocalDateTime verifyTime) {
        if (verifyTime == null) {
            return false;
        }
        return Duration.between(verifyTime, Yq.now()).toSeconds() <= paramService.getInt("verify.cancel_minutes") * 60L;
    }

    // ---------- 当日记录 #29 ----------

    /** 本景区某天的记录：all=true 需要景区管理员；否则只看本人的。含有效与已撤销，按核销时间倒序。 */
    public List<TodayRecordVo> todayRecords(VerifyPrincipal principal, String date, boolean all) {
        LocalDate day = parseDate(date);
        if (all && principal.role() != VerifyTypes.ROLE_MANAGER) {
            throw BizException.param("仅景区管理员可查看本景区全部记录");
        }
        LambdaQueryWrapper<VerifyRecordEntity> wrapper = new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getMerchantId, principal.merchantId())
                .eq(VerifyRecordEntity::getVerifyDate, day)
                .orderByDesc(VerifyRecordEntity::getVerifyTime)
                .orderByDesc(VerifyRecordEntity::getId);
        if (!all) {
            wrapper.eq(VerifyRecordEntity::getAccountId, principal.accountId());
        }
        List<VerifyRecordEntity> records = recordMapper.selectList(wrapper);
        Map<Long, String> operators = operatorNames(records);
        return records.stream().map(r -> toTodayVo(r, principal, operators)).toList();
    }

    // ---------- 统计 #30 ----------

    /** 本景区（全部账号）：今日有效、今日已撤销、本月有效（按 verify_date）。 */
    public VerifyStatsVo stats(VerifyPrincipal principal) {
        long merchantId = principal.merchantId();
        LocalDate today = Yq.today();
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate monthEnd = today.with(TemporalAdjusters.lastDayOfMonth());
        return new VerifyStatsVo(
                count(merchantId, VerifyTypes.RECORD_ACTIVE, today, today),
                count(merchantId, VerifyTypes.RECORD_CANCELLED, today, today),
                count(merchantId, VerifyTypes.RECORD_ACTIVE, monthStart, monthEnd));
    }

    private long count(long merchantId, int status, LocalDate from, LocalDate to) {
        return recordMapper.selectCount(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .eq(VerifyRecordEntity::getStatus, status)
                .between(VerifyRecordEntity::getVerifyDate, from, to));
    }

    // ---------- 后台分页 #76 ----------

    public PageResult<VerifyRecordAdminVo> pageAdmin(AdminRecordQuery q) {
        LambdaQueryWrapper<VerifyRecordEntity> wrapper = new LambdaQueryWrapper<>();
        if (q.merchantId() != null) {
            wrapper.eq(VerifyRecordEntity::getMerchantId, q.merchantId());
        }
        if (q.cardNoTail() != null && !q.cardNoTail().isBlank()) {
            wrapper.like(VerifyRecordEntity::getCardNo, q.cardNoTail().trim());
        }
        if (q.verifyType() != null) {
            wrapper.eq(VerifyRecordEntity::getVerifyType, q.verifyType());
        }
        if (q.status() != null) {
            wrapper.eq(VerifyRecordEntity::getStatus, q.status());
        }
        if (q.settleExclude() != null) {
            wrapper.eq(VerifyRecordEntity::getSettleExclude, q.settleExclude());
        }
        if (q.accountId() != null) {
            wrapper.eq(VerifyRecordEntity::getAccountId, q.accountId());
        }
        if (q.startTime() != null && !q.startTime().isBlank()) {
            wrapper.ge(VerifyRecordEntity::getVerifyTime, parseTime(q.startTime(), false));
        }
        if (q.endTime() != null && !q.endTime().isBlank()) {
            wrapper.le(VerifyRecordEntity::getVerifyTime, parseTime(q.endTime(), true));
        }
        wrapper.orderByDesc(VerifyRecordEntity::getVerifyTime).orderByDesc(VerifyRecordEntity::getId);
        Page<VerifyRecordEntity> page = recordMapper.selectPage(PageQuery.of(q.pageNo(), q.pageSize()).toPage(), wrapper);
        Map<Long, String> operators = operatorNames(page.getRecords());
        return PageResult.of(page).map(r -> toAdminVo(r, operators));
    }

    // ---------- 逐笔复核 #77 ----------

    /**
     * 逐笔复核（文档 B8、5.9.5）：标记不计费（原因必填）/ 恢复计费；可关联结算单。
     * 只对有效且未付款的记录；记录不删除。
     */
    @Transactional
    public void review(AdminPrincipal admin, long recordId, Integer settleExclude, String reason, Long statementId,
                       String requestId) {
        int target = settleExclude == null ? -1 : settleExclude;
        if (target != VerifyTypes.EXCLUDE_NO && target != VerifyTypes.EXCLUDE_YES) {
            throw BizException.param("settleExclude 只能是 1 不计费 / 0 恢复计费");
        }
        VerifyRecordEntity record = recordMapper.selectById(recordId);
        if (record == null) {
            throw BizException.param("记录不存在");
        }
        if (record.getStatus() == null || record.getStatus() != VerifyTypes.RECORD_ACTIVE) {
            throw BizException.param("已撤销记录不能复核");
        }
        if (record.getSettleStatus() != null && record.getSettleStatus() == VerifyTypes.SETTLE_YES) {
            throw BizException.param("该记录已结算付款，不可复核");
        }
        String trimmed = reason == null ? "" : reason.trim();
        if (target == VerifyTypes.EXCLUDE_YES && trimmed.isEmpty()) {
            throw BizException.param("标记不计费须填写原因");
        }
        int current = record.getSettleExclude() == null ? VerifyTypes.EXCLUDE_NO : record.getSettleExclude();
        boolean sameTarget = current == target;
        boolean sameStatement = statementId == null || Objects.equals(statementId, record.getStatementId());
        if (sameTarget && sameStatement) {
            return;
        }

        LocalDateTime now = Yq.now();
        LambdaUpdateWrapper<VerifyRecordEntity> update = new LambdaUpdateWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getId, recordId)
                .set(VerifyRecordEntity::getSettleExclude, target)
                .set(VerifyRecordEntity::getExcludeTime, now);
        if (target == VerifyTypes.EXCLUDE_YES) {
            update.set(VerifyRecordEntity::getExcludeReason, trimmed);
        } else {
            // 恢复计费：清空原因
            update.set(VerifyRecordEntity::getExcludeReason, null);
        }
        if (statementId != null) {
            update.set(VerifyRecordEntity::getStatementId, statementId);
        }
        recordMapper.update(null, update);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("settleExclude", target);
        after.put("reason", target == VerifyTypes.EXCLUDE_YES ? trimmed : null);
        after.put("statementId", statementId != null ? statementId : record.getStatementId());
        auditLog.log("review", "verify_record", recordId, Map.of("settleExclude", current), after,
                target == VerifyTypes.EXCLUDE_YES ? "标记不计费：" + trimmed : "恢复计费");
    }

    // ---------- 持卡人核销记录 #15 ----------

    /** 该卡全部记录（有效 + 已撤销）按核销时间倒序分页，附汇总。 */
    public CardRecordPageVo cardRecords(long cardId, long productId, Long pageNo, Long pageSize) {
        Page<VerifyRecordEntity> page = recordMapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(),
                new LambdaQueryWrapper<VerifyRecordEntity>()
                        .eq(VerifyRecordEntity::getCardId, cardId)
                        .orderByDesc(VerifyRecordEntity::getVerifyTime)
                        .orderByDesc(VerifyRecordEntity::getId));
        List<VerifyRecordEntity> active = recordMapper.selectList(new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getCardId, cardId)
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE));
        long merchantCount = active.stream().map(VerifyRecordEntity::getMerchantId).distinct().count();
        return new CardRecordPageVo(
                page.getRecords().stream().map(VerifyRecordService::toCardVo).toList(),
                page.getTotal(),
                page.getCurrent(),
                page.getSize(),
                new CardRecordSummaryVo(active.size(), merchantCount, remainThisYear(cardId, productId)));
    }

    /** 本年剩余次数：该卡产品的启用权益中没有任何年度限次 → null；否则取各有限次景区「限次 − 本景区今年有效次数」的最小值。 */
    private Integer remainThisYear(long cardId, long productId) {
        List<BenefitEntity> limited = benefitMapper.selectList(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getProductId, productId)
                .eq(BenefitEntity::getStatus, VerifyTypes.ENABLED)
                .gt(BenefitEntity::getLimitPerYear, 0));
        if (limited.isEmpty()) {
            return null;
        }
        LocalDate today = Yq.today();
        int min = Integer.MAX_VALUE;
        for (BenefitEntity b : limited) {
            long used = eligibility.usedThisYear(cardId, b.getMerchantId(), today);
            min = Math.min(min, (int) Math.max(0, b.getLimitPerYear() - used));
        }
        return min;
    }

    // ---------- 内部 ----------

    private Map<Long, String> operatorNames(List<VerifyRecordEntity> records) {
        Map<Long, String> names = new HashMap<>();
        List<Long> ids = records.stream()
                .map(VerifyRecordEntity::getAccountId)
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        if (!ids.isEmpty()) {
            for (VerifyAccountEntity a : accountMapper.selectBatchIds(ids)) {
                names.put(a.getId(), a.getRealName());
            }
        }
        return names;
    }

    private TodayRecordVo toTodayVo(VerifyRecordEntity r, VerifyPrincipal principal, Map<Long, String> operators) {
        boolean mine = r.getAccountId() != null && r.getAccountId() == principal.accountId();
        boolean supplement = r.getVerifyType() != null && r.getVerifyType() == VerifyTypes.TYPE_SUPPLEMENT;
        boolean canCancel = mine && !supplement
                && r.getStatus() != null && r.getStatus() == VerifyTypes.RECORD_ACTIVE
                && withinCancelWindow(r.getVerifyTime());
        return new TodayRecordVo(
                r.getId(),
                r.getVerifyTime(),
                r.getHolderMask(),
                tail(r.getCardNo()),
                r.getVerifyType() == null ? VerifyTypes.TYPE_SCAN : r.getVerifyType(),
                VerifyTypes.verifyTypeName(r.getVerifyType() == null ? VerifyTypes.TYPE_SCAN : r.getVerifyType()),
                r.getStatus() == null ? VerifyTypes.RECORD_ACTIVE : r.getStatus(),
                VerifyTypes.recordStatusName(r.getStatus() == null ? VerifyTypes.RECORD_ACTIVE : r.getStatus()),
                canCancel,
                operatorName(r, operators),
                r.getAccountId() == null ? 0 : r.getAccountId(),
                r.getCancelTime(),
                r.getCancelReason());
    }

    private static VerifyRecordAdminVo toAdminVo(VerifyRecordEntity r, Map<Long, String> operators) {
        int type = r.getVerifyType() == null ? VerifyTypes.TYPE_SCAN : r.getVerifyType();
        int status = r.getStatus() == null ? VerifyTypes.RECORD_ACTIVE : r.getStatus();
        return new VerifyRecordAdminVo(
                r.getId(),
                r.getVerifyTime(),
                tail(r.getCardNo()),
                r.getHolderMask(),
                r.getMerchantId(),
                r.getMerchantName(),
                type,
                VerifyTypes.verifyTypeName(type),
                r.getSettlePrice(),
                r.getSettleExclude() == null ? VerifyTypes.EXCLUDE_NO : r.getSettleExclude(),
                r.getExcludeReason(),
                r.getExcludeTime(),
                status,
                VerifyTypes.recordStatusName(status),
                r.getAccountId() == null ? 0 : r.getAccountId(),
                operatorName(r, operators),
                r.getStatementId(),
                r.getSettleStatus() == null ? VerifyTypes.SETTLE_NO : r.getSettleStatus(),
                r.getSupplementReason(),
                r.getCancelTime(),
                r.getCancelReason(),
                r.getIp());
    }

    private static CardRecordVo toCardVo(VerifyRecordEntity r) {
        int type = r.getVerifyType() == null ? VerifyTypes.TYPE_SCAN : r.getVerifyType();
        int status = r.getStatus() == null ? VerifyTypes.RECORD_ACTIVE : r.getStatus();
        return new CardRecordVo(r.getMerchantName(), r.getVerifyTime(), type, VerifyTypes.verifyTypeName(type),
                status, VerifyTypes.recordStatusName(status), r.getCancelTime());
    }

    private static String operatorName(VerifyRecordEntity r, Map<Long, String> operators) {
        if (r.getAccountId() == null || r.getAccountId() == 0) {
            return SUPPLEMENT_OPERATOR;
        }
        return operators.getOrDefault(r.getAccountId(), "账号#" + r.getAccountId());
    }

    private static String tail(String cardNo) {
        return cardNo == null ? "" : Yq.Masks.tail(cardNo, 4);
    }

    private static LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) {
            return Yq.today();
        }
        try {
            return LocalDate.parse(date.trim());
        } catch (DateTimeParseException e) {
            throw BizException.param("date 须为 yyyy-MM-dd");
        }
    }

    /** yyyy-MM-dd HH:mm:ss / ISO / 纯日期（纯日期按 dayEnd 取当天 23:59:59 或 00:00:00）。 */
    static LocalDateTime parseTime(String text, boolean dayEnd) {
        String s = text.trim();
        try {
            return LocalDateTime.parse(s, FLEXIBLE);
        } catch (DateTimeParseException ignored) {
            // 再试纯日期
        }
        try {
            LocalDate d = LocalDate.parse(s);
            return dayEnd ? d.atTime(23, 59, 59) : d.atStartOfDay();
        } catch (DateTimeParseException e) {
            throw BizException.param("时间格式须为 yyyy-MM-dd HH:mm:ss");
        }
    }
}
