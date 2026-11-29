package cn.yqcard.settle.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.VerifyRecordSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.BillableRecord;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.settle.SettleConsts;
import cn.yqcard.settle.dto.SettleCapRequest;
import cn.yqcard.settle.dto.SettlePayRequest;
import cn.yqcard.settle.entity.SettleItemEntity;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.mapper.SettleItemMapper;
import cn.yqcard.settle.mapper.SettleStatementMapper;
import cn.yqcard.settle.service.SettleCapCalculator.CapCard;
import cn.yqcard.settle.service.SettleCapCalculator.CapResult;
import cn.yqcard.settle.service.SettleRecordLookup.ExcludedRecord;
import cn.yqcard.settle.service.SettleRecordLookup.RecordExtra;
import cn.yqcard.settle.vo.SettleCapCardVo;
import cn.yqcard.settle.vo.SettleItemVo;
import cn.yqcard.settle.vo.SettlePreviewVo;
import cn.yqcard.settle.vo.SettlePreviewVo.SettlePreviewStatementVo;
import cn.yqcard.settle.vo.SettleStatementVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 结算单核心逻辑（文档 5.9）：出单、预览、确认封顶核减、红字冲减重出单、登记付款，以及明细查询。
 * 景区端的列表 / 详情 / 确认 / 提异议见 {@link SettleScenicService}。
 *
 * <p>出单：对每个有核销的商户各自一个事务（{@code PROPAGATION_NESTED}：外层没有事务时等同于新开事务并提交，
 * 单商户失败不影响其他商户；外层已有事务时用保存点隔离）。
 *
 * <p>状态流转一律 {@code UPDATE … WHERE id=? AND status=?}，影响行数为 0 即被并发修改，返回 7002。
 */
@Service
public class SettleStatementService {

    private static final Logger log = LoggerFactory.getLogger(SettleStatementService.class);
    private static final Pattern MONTH_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    /** 回看跨月补录 / 结转记录时的起点（很久以前） */
    private static final LocalDate EPOCH = LocalDate.of(2000, 1, 1);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final String TARGET_SETTLE_MONTH = "settle_month";

    private final SettleStatementMapper statementMapper;
    private final SettleItemMapper itemMapper;
    private final VerifyRecordSpi verifyRecordSpi;
    private final MerchantSpi merchantSpi;
    private final CardSpi cardSpi;
    private final SettleCapCalculator capCalculator;
    private final SettleRecordLookup recordLookup;
    private final SettleNotifyService notifier;
    private final AuditLogService auditLog;
    private final ParamService paramService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate perMerchantTx;

    public SettleStatementService(SettleStatementMapper statementMapper, SettleItemMapper itemMapper,
                                  VerifyRecordSpi verifyRecordSpi, MerchantSpi merchantSpi, CardSpi cardSpi,
                                  SettleCapCalculator capCalculator, SettleRecordLookup recordLookup,
                                  SettleNotifyService notifier, AuditLogService auditLog, ParamService paramService,
                                  ObjectMapper objectMapper, PlatformTransactionManager txManager) {
        this.statementMapper = statementMapper;
        this.itemMapper = itemMapper;
        this.verifyRecordSpi = verifyRecordSpi;
        this.merchantSpi = merchantSpi;
        this.cardSpi = cardSpi;
        this.capCalculator = capCalculator;
        this.recordLookup = recordLookup;
        this.notifier = notifier;
        this.auditLog = auditLog;
        this.paramService = paramService;
        this.objectMapper = objectMapper;
        this.perMerchantTx = new TransactionTemplate(txManager);
        this.perMerchantTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    // ------------------------------------------------------------------ 工具

    /** 校验 yyyy-MM 并解析；格式不对抛 1001。 */
    public static YearMonth parseMonth(String month) {
        if (month == null || !MONTH_PATTERN.matcher(month.trim()).matches()) {
            throw BizException.param("月份格式应为 yyyy-MM，如 2026-11");
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw BizException.param("月份格式应为 yyyy-MM，如 2026-11");
        }
    }

    /** 某结算月（yyyy-MM）的首末日。 */
    public static LocalDate[] monthRange(String settleMonth) {
        YearMonth ym = parseMonth(settleMonth);
        return new LocalDate[]{ym.atDay(1), ym.atEndOfMonth()};
    }

    /** 写接口的幂等键必填（文档 7.1）。 */
    public static void requireRequestId(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw BizException.param("requestId 必填");
        }
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ 出单

    /** 某月各商户本次要结算的记录（含跨月补录 / 结转）。 */
    private static final class Batch {
        final List<MerchantBrief> merchants;
        final Map<Long, List<BillableRecord>> recordsByMerchant = new LinkedHashMap<>();
        /** 核销日在本月之前、但归入本月结算单的记录（出单时封顶核减也要落在这一张单上） */
        final Set<Long> carriedIds = new HashSet<>();

        Batch(List<MerchantBrief> merchants) {
            this.merchants = merchants;
        }
    }

    /**
     * 生成某月结算单草稿（文档 5.9.3；每月 2 日 02:00 对上月执行，#80 可手动触发同一逻辑）。
     *
     * @return 本次新生成的结算单数（同月已存在的不重复生成）
     */
    public int generate(String month) {
        YearMonth ym = parseMonth(month);
        if (!ym.isBefore(YearMonth.from(Yq.today()))) {
            throw BizException.param("只能对已结束的月份出单，" + ym + " 尚未结束");
        }
        LocalDateTime start = Yq.now();
        Batch batch = collect(ym);
        CapResult cap = capFor(batch, ym);
        int generated = 0;
        int skipped = 0;
        int failed = 0;
        for (MerchantBrief merchant : batch.merchants) {
            List<BillableRecord> records = batch.recordsByMerchant.get(merchant.id());
            if (records == null) {
                continue;
            }
            try {
                Integer created = perMerchantTx.execute(status -> generateForMerchant(merchant, records, cap, ym));
                if (created != null && created > 0) {
                    generated++;
                } else {
                    skipped++;
                }
            } catch (DuplicateKeyException e) {
                // 并发出单：uk_merchant_month 兜底，同月只出一次
                skipped++;
            } catch (RuntimeException e) {
                failed++;
                log.error("结算出单失败 month={} merchant={} start={}", month, merchant.id(), start, e);
                notifier.generateFailed(month, merchant.id(),
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }
        LocalDateTime end = Yq.now();
        log.info("结算出单 month={} generated={} skipped={} failed={} start={} end={}",
                month, generated, skipped, failed, start, end);
        auditLog.log(SettleConsts.ACTION_GENERATE, TARGET_SETTLE_MONTH, month, null,
                Map.of("generated", generated, "skipped", skipped, "failed", failed),
                "结算出单 " + month + "：生成 " + generated + " 张，跳过 " + skipped + " 张，失败 " + failed + " 张");
        return generated;
    }

    /** 取各商户本月记录，以及核销日在本月之前、尚未挂单的跨月补录 / 结转记录。 */
    private Batch collect(YearMonth ym) {
        LocalDate first = ym.atDay(1);
        LocalDate last = ym.atEndOfMonth();
        Batch batch = new Batch(merchantSpi.listMerchants(null));
        for (MerchantBrief merchant : batch.merchants) {
            List<BillableRecord> carried = verifyRecordSpi.findBillable(merchant.id(), EPOCH, first.minusDays(1));
            List<BillableRecord> inMonth = verifyRecordSpi.findBillable(merchant.id(), first, last);
            if (carried.isEmpty() && inMonth.isEmpty()) {
                continue;
            }
            List<BillableRecord> all = new ArrayList<>(carried);
            all.addAll(inMonth);
            all.sort(Comparator.comparing(BillableRecord::verifyTime).thenComparing(BillableRecord::recordId));
            batch.recordsByMerchant.put(merchant.id(), all);
            for (BillableRecord r : carried) {
                batch.carriedIds.add(r.recordId());
            }
        }
        return batch;
    }

    private CapResult capFor(Batch batch, YearMonth ym) {
        if (batch.recordsByMerchant.isEmpty() && batch.carriedIds.isEmpty()) {
            return new CapResult(paramService.getDecimal(SettleCapCalculator.PARAM_CAP_AMOUNT), List.of());
        }
        return capCalculator.compute(ym, r -> batch.carriedIds.contains(r.recordId()));
    }

    /** 单个商户的出单事务：草稿结算单 + 核销明细行 + 挂单；同月已存在则返回 0。 */
    int generateForMerchant(MerchantBrief merchant, List<BillableRecord> records, CapResult cap, YearMonth ym) {
        String month = ym.toString();
        Long existing = statementMapper.selectCount(new LambdaQueryWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getMerchantId, merchant.id())
                .eq(SettleStatementEntity::getSettleMonth, month));
        if (existing != null && existing > 0) {
            return 0;
        }
        BigDecimal countAmount = ZERO;
        for (BillableRecord r : records) {
            countAmount = countAmount.add(money(r.settlePrice()));
        }
        // 已确认 / 已付款的旧结算单里后来被判不计费的记录，按 5.13 #10 在本月以红字行冲减
        List<ExcludedRecord> redRows = recordLookup.unreversedExcludedOfClosedStatements(merchant.id());
        BigDecimal adjustAmount = ZERO;
        for (ExcludedRecord e : redRows) {
            adjustAmount = adjustAmount.subtract(money(e.settlePrice()));
        }
        BigDecimal capDeduction = cap.merchantDeduction(merchant.id()).negate();

        SettleStatementEntity st = new SettleStatementEntity();
        st.setMerchantId(merchant.id());
        st.setMerchantName(merchant.merchantName());
        st.setSettleMonth(month);
        st.setVersion(1);
        st.setVerifyCount(records.size());
        st.setUnitPrice(resolveUnitPrice(merchant.id(), records));
        st.setCountAmount(countAmount);
        st.setAdjustAmount(adjustAmount);
        st.setCapDeduction(capDeduction);
        st.setPayableAmount(countAmount.add(adjustAmount).add(capDeduction));
        st.setStatus(SettleConsts.STATUS_DRAFT);
        st.setConfirmDeadline(initialDeadline(ym));
        st.setReviewRounds(0);
        statementMapper.insert(st);

        for (BillableRecord r : records) {
            itemMapper.insert(verifyItem(st, r, ym));
        }
        verifyRecordSpi.attachStatement(records.stream().map(BillableRecord::recordId).toList(), st.getId());
        for (ExcludedRecord e : redRows) {
            itemMapper.insert(redItem(st, e));
        }
        auditLog.log(SettleConsts.ACTION_GENERATE, SettleConsts.TARGET_STATEMENT, st.getId(), null, snapshot(st),
                "生成结算单草稿：" + merchant.merchantName() + " " + month + "，核销 " + records.size() + " 次，红字 "
                        + redRows.size() + " 行");
        return 1;
    }

    /** 首次出单的确认截止日 = 结算月份次月 N 日（参数 settle.confirm_deadline_day）。 */
    private LocalDate initialDeadline(YearMonth ym) {
        YearMonth next = ym.plusMonths(1);
        return next.atDay(Math.min(paramService.getInt("settle.confirm_deadline_day"), next.lengthOfMonth()));
    }

    /** 出单时的合同单价快照：商户 × 卡产品的当前结算单价；取不到时退回首条记录的单价。 */
    private BigDecimal resolveUnitPrice(long merchantId, List<BillableRecord> records) {
        long productId = cardSpi.findById(records.get(0).cardId()).map(CardBrief::productId).orElse(1L);
        BigDecimal price = merchantSpi.findBenefit(merchantId, productId)
                .map(BenefitBrief::settlePrice)
                .filter(p -> p != null && p.signum() > 0)
                .orElse(records.get(0).settlePrice());
        return money(price);
    }

    private static SettleItemEntity verifyItem(SettleStatementEntity st, BillableRecord r, YearMonth ym) {
        SettleItemEntity it = new SettleItemEntity();
        it.setStatementId(st.getId());
        it.setVerifyRecordId(r.recordId());
        it.setItemType(SettleConsts.ITEM_VERIFY);
        it.setVersion(st.getVersion());
        it.setCardId(r.cardId());
        it.setCardNoTail(Yq.Masks.tail(r.cardNo(), 4));
        it.setHolderMask(r.holderMask());
        it.setVerifyTime(r.verifyTime());
        it.setQty(1);
        BigDecimal price = money(r.settlePrice());
        it.setUnitPrice(price);
        it.setAmount(price);
        it.setRemark(remarkOf(r, ym));
        return it;
    }

    /** 后台补录且核销日在此前月份 →「跨月补录」；其它此前月份的未挂单记录 →「跨月结转」。 */
    private static String remarkOf(BillableRecord r, YearMonth ym) {
        boolean inMonth = !r.verifyTime().toLocalDate().isBefore(ym.atDay(1));
        boolean supplement = r.verifyType() == SettleConsts.VERIFY_TYPE_SUPPLEMENT;
        if (!inMonth) {
            return supplement ? SettleConsts.REMARK_CROSS_MONTH : SettleConsts.REMARK_CARRIED;
        }
        return supplement ? SettleConsts.REMARK_SUPPLEMENT : null;
    }

    private static SettleItemEntity redItem(SettleStatementEntity st, ExcludedRecord e) {
        SettleItemEntity it = new SettleItemEntity();
        it.setStatementId(st.getId());
        it.setVerifyRecordId(e.recordId());
        it.setItemType(SettleConsts.ITEM_RED_REVERSE);
        it.setVersion(st.getVersion());
        it.setCardId(e.cardId());
        it.setCardNoTail(Yq.Masks.tail(e.cardNo(), 4));
        it.setHolderMask(e.holderMask());
        it.setVerifyTime(e.verifyTime());
        it.setQty(1);
        BigDecimal price = money(e.settlePrice());
        it.setUnitPrice(price);
        it.setAmount(price.negate());
        it.setRemark(e.reason() == null || e.reason().isBlank() ? "逐笔复核：不计费" : e.reason().trim());
        return it;
    }

    private static SettleItemEntity capItem(SettleStatementEntity st, CapCard card, BigDecimal amount, String remark) {
        SettleItemEntity it = new SettleItemEntity();
        it.setStatementId(st.getId());
        it.setItemType(SettleConsts.ITEM_CAP_DEDUCTION);
        it.setVersion(st.getVersion());
        it.setCardId(card.cardId());
        it.setCardNoTail(card.cardNoTail());
        it.setHolderMask(card.holderMask());
        it.setQty(1);
        it.setUnitPrice(ZERO);
        it.setAmount(amount.negate());
        it.setRemark(remark);
        return it;
    }

    // ------------------------------------------------------------------ 预览

    /** 后台 #79：某月的结算预览（已出单的取结算单，未出单的按核销记录试算）+ 超封顶清单。 */
    public SettlePreviewVo preview(String month) {
        YearMonth ym = parseMonth(month);
        Batch batch = collect(ym);
        Map<Long, SettleStatementEntity> existing = statementsOfMonth(month);
        // 已出单的跨月补录记录已挂单、collect 不到，用明细行补回，保证核减归属与出单时一致
        if (!existing.isEmpty()) {
            batch.carriedIds.addAll(itemMapper.selectList(new LambdaQueryWrapper<SettleItemEntity>()
                            .in(SettleItemEntity::getStatementId, existing.values().stream().map(SettleStatementEntity::getId).toList())
                            .eq(SettleItemEntity::getItemType, SettleConsts.ITEM_VERIFY))
                    .stream().map(SettleItemEntity::getVerifyRecordId).filter(id -> id != null).toList());
        }
        CapResult cap = capFor(batch, ym);
        Map<Long, String> merchantNames = merchantNames(batch, existing);

        TreeSet<Long> merchantIds = new TreeSet<>(existing.keySet());
        merchantIds.addAll(batch.recordsByMerchant.keySet());
        List<SettlePreviewStatementVo> statements = new ArrayList<>();
        for (Long merchantId : merchantIds) {
            SettleStatementEntity st = existing.get(merchantId);
            if (st != null) {
                statements.add(new SettlePreviewStatementVo(st.getId(), true, st.getMerchantId(), st.getMerchantName(),
                        st.getVerifyCount(), st.getUnitPrice(), st.getCountAmount(), st.getAdjustAmount(),
                        st.getCapDeduction(), st.getPayableAmount(), st.getStatus(), SettleConsts.statusName(st.getStatus())));
                continue;
            }
            List<BillableRecord> records = batch.recordsByMerchant.get(merchantId);
            BigDecimal countAmount = ZERO;
            for (BillableRecord r : records) {
                countAmount = countAmount.add(money(r.settlePrice()));
            }
            BigDecimal capDeduction = cap.merchantDeduction(merchantId).negate();
            statements.add(new SettlePreviewStatementVo(null, false, merchantId, merchantNames.get(merchantId),
                    records.size(), resolveUnitPrice(merchantId, records), countAmount, ZERO, capDeduction,
                    countAmount.add(capDeduction), SettleConsts.STATUS_DRAFT, SettleConsts.statusName(SettleConsts.STATUS_DRAFT)));
        }
        List<SettleCapCardVo> capList = new ArrayList<>();
        for (CapCard card : cap.cards()) {
            List<SettleCapCardVo.ByMerchant> byMerchant = card.byMerchant().entrySet().stream()
                    .map(en -> new SettleCapCardVo.ByMerchant(en.getKey(), merchantNames.get(en.getKey()), en.getValue()))
                    .toList();
            capList.add(new SettleCapCardVo(card.cardId(), card.cardNoTail(), card.holderMask(), card.totalCount(),
                    card.totalAmount(), card.overCap(), card.suggestDeduction(), byMerchant));
        }
        return new SettlePreviewVo(statements, capList, cap.total());
    }

    private Map<Long, SettleStatementEntity> statementsOfMonth(String month) {
        Map<Long, SettleStatementEntity> byMerchant = new LinkedHashMap<>();
        for (SettleStatementEntity st : statementMapper.selectList(new LambdaQueryWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getSettleMonth, month))) {
            byMerchant.put(st.getMerchantId(), st);
        }
        return byMerchant;
    }

    private Map<Long, String> merchantNames(Batch batch, Map<Long, SettleStatementEntity> existing) {
        Map<Long, String> names = new HashMap<>();
        for (MerchantBrief m : batch.merchants) {
            names.put(m.id(), m.merchantName());
        }
        existing.values().forEach(st -> names.putIfAbsent(st.getMerchantId(), st.getMerchantName()));
        batch.recordsByMerchant.forEach((merchantId, records) -> {
            if (!names.containsKey(merchantId) && !records.isEmpty()) {
                names.put(merchantId, records.get(0).merchantName());
            }
        });
        return names;
    }

    // ------------------------------------------------------------------ 后台状态流转

    /**
     * #81 财务确认封顶核减（草稿 → 待确认），追加 item_type=3 明细行并通知景区。
     * capDeduction 必须等于「各卡最终核减额之和」的相反数；分卡最终核减额 = 调整值（如有）否则建议额。
     */
    @Transactional
    public SettleStatementVo confirmCap(long id, SettleCapRequest req) {
        requireRequestId(req.requestId());
        SettleStatementEntity st = require(id);
        if (st.getStatus() != SettleConsts.STATUS_DRAFT) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED,
                    "结算单当前为「" + SettleConsts.statusName(st.getStatus()) + "」，只有草稿可确认封顶核减");
        }
        if (req.capDeduction() == null) {
            throw BizException.param("capDeduction 必填");
        }
        BigDecimal capDeduction = req.capDeduction().setScale(2, RoundingMode.HALF_UP);
        if (capDeduction.signum() > 0) {
            throw new BizException(ErrorCode.CAP_AMOUNT_INVALID, "封顶核减金额须小于或等于 0");
        }
        BigDecimal billable = money(st.getCountAmount()).add(money(st.getAdjustAmount()));
        if (capDeduction.abs().compareTo(billable) > 0) {
            throw new BizException(ErrorCode.CAP_AMOUNT_INVALID, "封顶核减金额超出按次金额 " + billable.toPlainString());
        }
        Map<String, Object> before = snapshot(st);

        // 分卡最终核减额（正数）：默认取建议额，有调整的取调整值
        Set<Long> recordIds = statementRecordIds(id);
        CapResult cap = capCalculator.compute(parseMonth(st.getSettleMonth()), r -> recordIds.contains(r.recordId()));
        Map<Long, BigDecimal> finalByCard = new LinkedHashMap<>();
        for (CapCard card : cap.cards()) {
            BigDecimal suggested = cap.suggestFor(card.cardId(), st.getMerchantId());
            if (suggested.signum() > 0) {
                finalByCard.put(card.cardId(), suggested);
            }
        }
        Map<Long, String> reasons = new HashMap<>();
        List<SettleCapRequest.SettleCapAdjustment> adjustments = req.adjustments() == null ? List.of() : req.adjustments();
        for (SettleCapRequest.SettleCapAdjustment adj : adjustments) {
            if (adj.cardId() == null) {
                throw BizException.param("adjustments.cardId 必填");
            }
            if (adj.amount() == null) {
                throw BizException.param("adjustments.amount 必填");
            }
            if (adj.reason() == null || adj.reason().isBlank()) {
                throw BizException.param("adjustments.reason 必填（调整须填原因）");
            }
            BigDecimal amount = adj.amount().setScale(2, RoundingMode.HALF_UP);
            if (amount.signum() > 0) {
                throw new BizException(ErrorCode.CAP_AMOUNT_INVALID, "分卡核减金额须小于或等于 0");
            }
            BigDecimal suggested = finalByCard.get(adj.cardId());
            if (suggested == null) {
                throw BizException.param("卡 " + adj.cardId() + " 不在本结算单的超封顶清单中");
            }
            if (amount.abs().compareTo(suggested) > 0) {
                throw new BizException(ErrorCode.CAP_AMOUNT_INVALID,
                        "卡 " + adj.cardId() + " 的核减金额 " + amount.abs().toPlainString()
                                + " 超过建议核减额 " + suggested.toPlainString());
            }
            finalByCard.put(adj.cardId(), amount.abs());
            reasons.put(adj.cardId(), adj.reason().trim());
        }
        BigDecimal total = ZERO;
        for (BigDecimal value : finalByCard.values()) {
            total = total.add(value);
        }
        if (capDeduction.compareTo(total.negate()) != 0) {
            throw new BizException(ErrorCode.CAP_AMOUNT_INVALID,
                    "封顶核减合计应为 " + total.negate().toPlainString() + "（各卡核减额之和），当前为 "
                            + capDeduction.toPlainString());
        }

        BigDecimal payable = billable.add(capDeduction);
        int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getId, id)
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_DRAFT)
                .set(SettleStatementEntity::getCapDeduction, capDeduction)
                .set(SettleStatementEntity::getPayableAmount, payable)
                .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "结算单状态已变化，请刷新后重试");
        }
        for (CapCard card : cap.cards()) {
            BigDecimal amount = finalByCard.get(card.cardId());
            if (amount == null || amount.signum() <= 0) {
                continue;
            }
            String reason = reasons.get(card.cardId());
            itemMapper.insert(capItem(st, card, amount, reason == null ? SettleConsts.REMARK_OVER_CAP : reason));
        }
        SettleStatementEntity saved = require(id);
        List<Map<String, Object>> rows = new ArrayList<>();
        finalByCard.forEach((cardId, amount) -> rows.add(Map.of("cardId", cardId, "amount", amount.negate())));
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", saved.getStatus());
        after.put("capDeduction", saved.getCapDeduction());
        after.put("payableAmount", saved.getPayableAmount());
        after.put("capRows", rows);
        auditLog.log(SettleConsts.ACTION_CAP_CONFIRM, SettleConsts.TARGET_STATEMENT, id, before, after,
                "财务确认封顶核减 " + saved.getCapDeduction().toPlainString() + "，结算单进入待确认");
        notifier.statementPending(saved);
        return toVo(saved, null);
    }

    /** 这张结算单核销明细行对应的核销记录 id。 */
    private Set<Long> statementRecordIds(long statementId) {
        return itemMapper.selectList(new LambdaQueryWrapper<SettleItemEntity>()
                        .eq(SettleItemEntity::getStatementId, statementId)
                        .eq(SettleItemEntity::getItemType, SettleConsts.ITEM_VERIFY))
                .stream().map(SettleItemEntity::getVerifyRecordId).filter(recordId -> recordId != null)
                .collect(Collectors.toSet());
    }

    /**
     * #82 红字冲减重出单（有异议 → 待确认）：version+1、追加红字冲减行、确认截止日 = 重出日 + 5 天、复核轮次 +1。
     * 复核轮次已达上限（settle.max_review_rounds）时不再重出，挂起并备注「转线下协商」。
     */
    @Transactional
    public SettleStatementVo regenerate(long id, String requestId) {
        requireRequestId(requestId);
        SettleStatementEntity st = require(id);
        if (st.getStatus() != SettleConsts.STATUS_OBJECTION) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED,
                    "结算单当前为「" + SettleConsts.statusName(st.getStatus()) + "」，只有「有异议」可红字冲减重出单");
        }
        Map<String, Object> before = snapshot(st);
        int maxRounds = paramService.getInt("settle.max_review_rounds");
        int rounds = st.getReviewRounds() == null ? 0 : st.getReviewRounds();
        if (rounds >= maxRounds) {
            statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                    .eq(SettleStatementEntity::getId, id)
                    .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_OBJECTION)
                    .set(SettleStatementEntity::getRemark, SettleConsts.REMARK_OFFLINE));
            SettleStatementEntity saved = require(id);
            auditLog.log(SettleConsts.ACTION_REGENERATE, SettleConsts.TARGET_STATEMENT, id, before,
                    Map.of("status", saved.getStatus(), "remark", saved.getRemark()),
                    "复核轮次已达上限（" + maxRounds + " 轮），转线下协商，不再自动确认");
            return toVo(saved, null);
        }
        List<ExcludedRecord> redRows = recordLookup.excludedRecordsOfStatement(id);
        BigDecimal redTotal = ZERO;
        for (ExcludedRecord e : redRows) {
            redTotal = redTotal.add(money(e.settlePrice()));
        }
        int newVersion = (st.getVersion() == null ? 1 : st.getVersion()) + 1;
        LocalDate deadline = Yq.today().plusDays(paramService.getInt("settle.reissue_confirm_days"));
        BigDecimal adjustAmount = money(st.getAdjustAmount()).subtract(redTotal);
        BigDecimal payable = money(st.getCountAmount()).add(adjustAmount).add(money(st.getCapDeduction()));
        int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getId, id)
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_OBJECTION)
                .eq(SettleStatementEntity::getVersion, st.getVersion())
                .set(SettleStatementEntity::getVersion, newVersion)
                .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                .set(SettleStatementEntity::getAdjustAmount, adjustAmount)
                .set(SettleStatementEntity::getPayableAmount, payable)
                .set(SettleStatementEntity::getConfirmDeadline, deadline)
                .set(SettleStatementEntity::getReviewRounds, rounds + 1)
                .setSql("confirm_type = NULL, confirm_time = NULL"));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "结算单状态已变化，请刷新后重试");
        }
        st.setVersion(newVersion);
        for (ExcludedRecord e : redRows) {
            itemMapper.insert(redItem(st, e));
        }
        SettleStatementEntity saved = require(id);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("version", newVersion);
        after.put("status", saved.getStatus());
        after.put("adjustAmount", saved.getAdjustAmount());
        after.put("payableAmount", saved.getPayableAmount());
        after.put("confirmDeadline", deadline);
        after.put("redRows", redRows.size());
        auditLog.log(SettleConsts.ACTION_REGENERATE, SettleConsts.TARGET_STATEMENT, id, before, after,
                "红字冲减重出单 v" + newVersion + "：冲减 " + redRows.size() + " 行共 " + redTotal.negate().toPlainString());
        notifier.statementReissued(saved);
        return toVo(saved, null);
    }

    /** #83 登记付款（已确认 → 已付款），核销记录 settle_status=1。 */
    @Transactional
    public SettleStatementVo pay(long id, SettlePayRequest req) {
        if (req.payTime() == null) {
            throw BizException.param("payTime 必填");
        }
        if (req.payTime().isAfter(Yq.now().plusDays(1))) {
            throw BizException.param("付款时间不能晚于今天");
        }
        SettleStatementEntity st = require(id);
        if (st.getStatus() != SettleConsts.STATUS_CONFIRMED) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, st.getStatus() == SettleConsts.STATUS_PAID
                    ? "结算单已付款"
                    : "结算单当前为「" + SettleConsts.statusName(st.getStatus()) + "」，确认后才能登记付款");
        }
        Map<String, Object> before = snapshot(st);
        String voucher = req.voucherUrl() == null || req.voucherUrl().isBlank() ? null : req.voucherUrl().trim();
        if (voucher != null && voucher.length() > 512) {
            throw BizException.param("voucherUrl 过长（最多 512 字符）");
        }
        int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getId, id)
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_CONFIRMED)
                .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_PAID)
                .set(SettleStatementEntity::getPayTime, req.payTime().withNano(0))
                .set(SettleStatementEntity::getPayVoucher, voucher));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "结算单状态已变化，请刷新后重试");
        }
        verifyRecordSpi.markSettled(id);
        SettleStatementEntity saved = require(id);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", saved.getStatus());
        after.put("payTime", saved.getPayTime());
        after.put("payVoucher", saved.getPayVoucher());
        auditLog.log(SettleConsts.ACTION_PAY, SettleConsts.TARGET_STATEMENT, id, before, after,
                "登记付款 " + (saved.getPayableAmount() == null ? "" : saved.getPayableAmount().toPlainString()));
        return toVo(saved, null);
    }

    // ------------------------------------------------------------------ 查询

    public SettleStatementEntity require(long id) {
        SettleStatementEntity st = statementMapper.selectById(id);
        if (st == null) {
            throw BizException.param("结算单不存在");
        }
        return st;
    }

    /** 结算单全部明细行（按类型、时间），导出用。 */
    public List<SettleItemEntity> itemsOfStatement(long statementId) {
        return itemMapper.selectList(new LambdaQueryWrapper<SettleItemEntity>()
                .eq(SettleItemEntity::getStatementId, statementId)
                .orderByAsc(SettleItemEntity::getItemType)
                .orderByAsc(SettleItemEntity::getVerifyTime)
                .orderByAsc(SettleItemEntity::getId));
    }

    /** 分页查询结算明细（景区端 #33）。 */
    public PageResult<SettleItemEntity> pageItems(long statementId, Integer itemType, Long pageNo, Long pageSize) {
        Page<SettleItemEntity> page = itemMapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(),
                new LambdaQueryWrapper<SettleItemEntity>()
                        .eq(SettleItemEntity::getStatementId, statementId)
                        .eq(itemType != null, SettleItemEntity::getItemType, itemType)
                        .orderByAsc(SettleItemEntity::getItemType)
                        .orderByAsc(SettleItemEntity::getVerifyTime)
                        .orderByAsc(SettleItemEntity::getId));
        return PageResult.of(page);
    }

    /** 明细行补上核销员 / 核销方式 / 是否仍计费（只读核销域表）。 */
    public List<SettleItemVo> toItemVos(List<SettleItemEntity> items) {
        List<Long> recordIds = items.stream().map(SettleItemEntity::getVerifyRecordId).filter(recordId -> recordId != null).toList();
        Map<Long, RecordExtra> extras = recordLookup.extras(recordIds);
        return items.stream().map(it -> {
            RecordExtra extra = it.getVerifyRecordId() == null ? null : extras.get(it.getVerifyRecordId());
            boolean included = it.getItemType() == SettleConsts.ITEM_VERIFY && extra != null && !extra.excluded();
            String operator = extra == null
                    ? (it.getItemType() == SettleConsts.ITEM_VERIFY ? SettleRecordLookup.OPERATOR_SUPPLEMENT : null)
                    : extra.operatorName();
            return new SettleItemVo(it.getId(), it.getItemType(), SettleConsts.itemName(it.getItemType()), it.getVerifyTime(),
                    it.getCardNoTail(), it.getHolderMask(), operator,
                    extra == null ? null : SettleConsts.verifyTypeName(extra.verifyType()),
                    it.getUnitPrice(), it.getAmount(), it.getRemark(), included);
        }).toList();
    }

    public SettleStatementVo toVo(SettleStatementEntity st, Integer cancelledCount) {
        return SettleStatementVo.of(st, objectMapper, cancelledCount);
    }

    /** 某商户在某月的已撤销笔数（结算单详情里单列）。 */
    public int cancelledCount(SettleStatementEntity st) {
        LocalDate[] range = monthRange(st.getSettleMonth());
        return recordLookup.cancelledCount(st.getMerchantId(), range[0], range[1]);
    }

    /** 本结算单核销明细行里包含这些核销记录的条数（提异议时校验归属）。 */
    public long countRecordIdsInStatement(long statementId, List<Long> recordIds) {
        Long count = itemMapper.selectCount(new LambdaQueryWrapper<SettleItemEntity>()
                .eq(SettleItemEntity::getStatementId, statementId)
                .eq(SettleItemEntity::getItemType, SettleConsts.ITEM_VERIFY)
                .in(SettleItemEntity::getVerifyRecordId, recordIds));
        return count == null ? 0 : count;
    }

    /** 把异议记录 id 列表序列化为 JSON（t_settle_statement.objection_record_ids）。 */
    String toJson(List<Long> recordIds) {
        try {
            return objectMapper.writeValueAsString(recordIds);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化异议记录失败", e);
        }
    }

    // ------------------------------------------------------------------ 定时任务逻辑

    /** 逾期默认确认（每日 02:00）：「待确认」且已过确认截止日 → 已确认（confirm_type=2），写审计。 */
    @Transactional
    public int confirmOverdue(LocalDate today) {
        List<SettleStatementEntity> overdue = statementMapper.selectList(new LambdaQueryWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                .lt(SettleStatementEntity::getConfirmDeadline, today));
        int count = 0;
        for (SettleStatementEntity st : overdue) {
            int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                    .eq(SettleStatementEntity::getId, st.getId())
                    .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                    .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_CONFIRMED)
                    .set(SettleStatementEntity::getConfirmType, SettleConsts.CONFIRM_OVERDUE)
                    .set(SettleStatementEntity::getConfirmTime, Yq.now().withNano(0)));
            if (updated == 0) {
                continue;
            }
            count++;
            auditLog.logSystem(SettleConsts.ACTION_AUTO_CONFIRM, SettleConsts.TARGET_STATEMENT, st.getId(),
                    "逾期默认确认：" + st.getMerchantName() + " " + st.getSettleMonth() + "，截止日 " + st.getConfirmDeadline()
                            + "，应结 " + (st.getPayableAmount() == null ? "" : st.getPayableAmount().toPlainString()));
        }
        return count;
    }

    /** 结算确认提醒（每月 remind_day 10:00）：仍为「待确认」的结算单短信提醒景区，按「结算单 + 提醒日」去重。 */
    public int remindPending(LocalDate today) {
        List<SettleStatementEntity> pending = statementMapper.selectList(new LambdaQueryWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                .ge(SettleStatementEntity::getConfirmDeadline, today));
        int count = 0;
        for (SettleStatementEntity st : pending) {
            if (recordLookup.remindedToday(st.getId(), today)) {
                continue;
            }
            notifier.statementRemind(st);
            count++;
        }
        return count;
    }

    /** 结算单当前「待确认」且未过截止日；否则按文档返回 7001（已确认 / 已逾期）或 7002（状态不允许）。 */
    static void requirePending(SettleStatementEntity st) {
        if (st.getStatus() == SettleConsts.STATUS_CONFIRMED || st.getStatus() == SettleConsts.STATUS_PAID) {
            throw new BizException(ErrorCode.STATEMENT_CLOSED, "结算单已确认");
        }
        if (st.getStatus() != SettleConsts.STATUS_PENDING) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED,
                    "结算单当前为「" + SettleConsts.statusName(st.getStatus()) + "」，不能确认或提异议");
        }
        if (Yq.today().isAfter(st.getConfirmDeadline())) {
            throw new BizException(ErrorCode.STATEMENT_CLOSED,
                    "已过确认截止日 " + st.getConfirmDeadline() + "，系统已视为确认");
        }
    }

    /** 结算单关键快照（审计 before/after 用，不含敏感信息）。 */
    static Map<String, Object> snapshot(SettleStatementEntity st) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("status", st.getStatus());
        map.put("version", st.getVersion());
        map.put("countAmount", st.getCountAmount());
        map.put("adjustAmount", st.getAdjustAmount());
        map.put("capDeduction", st.getCapDeduction());
        map.put("payableAmount", st.getPayableAmount());
        map.put("confirmDeadline", st.getConfirmDeadline());
        map.put("confirmType", st.getConfirmType());
        map.put("reviewRounds", st.getReviewRounds());
        map.put("remark", st.getRemark());
        return map;
    }
}
