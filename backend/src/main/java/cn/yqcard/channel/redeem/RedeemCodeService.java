package cn.yqcard.channel.redeem;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.excel.ExcelSupport;
import cn.yqcard.channel.order.ChannelOrderEntity;
import cn.yqcard.channel.order.ChannelOrderService;
import cn.yqcard.channel.redeem.dto.GenerateCodesCmd;
import cn.yqcard.channel.redeem.vo.AdminRedeemCodeVo;
import cn.yqcard.channel.redeem.vo.ChannelRedeemCodeVo;
import cn.yqcard.channel.redeem.vo.GenerateCodesResultVo;
import cn.yqcard.channel.redeem.vo.RedeemCardVo;
import cn.yqcard.channel.redeem.vo.RedeemOutcome;
import cn.yqcard.channel.registry.ChannelService;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 兑换码：生成（后台）、列表（后台 / 工会端，只给掩码）、导出（工会端，完整码只在这里）、持卡人兑换、到期作废。
 *
 * <p>生成算法（文档 5.2.1）：31 字符集、SecureRandom、长度读参数 redeem.length；
 * 去重靠 t_redeem_code.code 唯一索引，1,000 条一批插入，撞键的码单独重生成后重试（最多 3 次）。
 * 兑换校验顺序（5.2.2）：格式 → 存在 → 未使用 → 未过截止（过期则置为已作废并返回 6003）→ 事务：
 * 先条件更新「占码」再开卡，开卡失败整单回滚、码回到未使用。
 */
@Slf4j
@Service
public class RedeemCodeService {
    /** 31 个字符：去掉 O I L 与 0 1。 */
    static final String CODE_CHARSET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final String PARAM_LENGTH = "redeem.length";
    static final String PARAM_EXPIRE_DEFAULT = "redeem.expire_default";
    static final String EXPIRE_NEXT_YEAR_PREFIX = "next-year-";
    static final String NOTIFY_REDEEM_EXPORTED = "redeem_exported";

    private static final int INSERT_BATCH_SIZE = 1000;
    private static final int MAX_REGENERATE_ROUNDS = 3;
    private static final DateTimeFormatter BATCH_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private final RedeemCodeMapper mapper;
    private final ChannelOrderService orderService;
    private final ChannelService channelService;
    private final CardSpi cardSpi;
    private final ParamService paramService;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    /** 码的随机源；默认 SecureRandom，测试可替换以构造撞键场景。 */
    private CodeSource codeSource = this::randomCode;

    /** 随机码来源（长度由参数决定）。 */
    @FunctionalInterface
    interface CodeSource {
        String next(int length);
    }

    public RedeemCodeService(RedeemCodeMapper mapper, ChannelOrderService orderService, ChannelService channelService,
                             CardSpi cardSpi, ParamService paramService, AuditLogService auditLog,
                             NotifyService notifyService, JdbcTemplate jdbc) {
        this.mapper = mapper;
        this.orderService = orderService;
        this.channelService = channelService;
        this.cardSpi = cardSpi;
        this.paramService = paramService;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
    }

    /** 仅测试用：替换随机码来源（例如先返回一个已存在的码来验证撞键重试）。 */
    void setCodeSource(CodeSource codeSource) {
        this.codeSource = codeSource;
    }

    void resetCodeSource() {
        this.codeSource = this::randomCode;
    }

    // ===================== 生成（#90） =====================

    @Transactional
    public GenerateCodesResultVo generate(long orderId, GenerateCodesCmd cmd) {
        if (cmd.requestId() == null || cmd.requestId().isBlank()) {
            throw BizException.param("requestId 必填");
        }
        ChannelOrderEntity order = orderService.requireById(orderId);
        orderService.requireExecuting(order);
        orderService.requireDeliverMode(order, ChannelStatus.DELIVER_CODE);
        // 所有状态的码都算已生成（作废的不补，运营需要时按剩余可生成数追加）
        int remaining = order.getCardQty() - countByOrder(orderId);
        int qty = cmd.qty() == null ? remaining : cmd.qty();
        if (qty <= 0 || qty > remaining) {
            throw BizException.param("超出卡量，本单还可生成 " + Math.max(remaining, 0) + " 个");
        }
        LocalDate expireDate = resolveExpireDate(cmd.redeemExpireDate());
        LocalDateTime expireTime = expireDate.atTime(23, 59, 59);
        String batchNo = nextBatchNo();
        int inserted = insertCodes(order, qty, batchNo, expireTime);
        orderService.setRedeemExpireDateIfAbsent(orderId, expireDate);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("generated", inserted);
        after.put("batchNo", batchNo);
        after.put("redeemExpireDate", expireDate.format(DATE));
        auditLog.log("redeem_generate", "channel_order", orderId, null, after,
                "生成兑换码 " + inserted + " 个，批次 " + batchNo);
        // 显式 qty 的重试会再生成一批（本期可接受，不为此引入新表）；默认 qty 天然幂等
        log.info("生成兑换码 orderNo={} batchNo={} qty={} expire={}", order.getOrderNo(), batchNo, inserted, expireDate);
        return new GenerateCodesResultVo(inserted, batchNo);
    }

    // ===================== 列表（#91 后台 / #47 工会端） =====================

    public PageResult<AdminRedeemCodeVo> pageAdmin(long orderId, Integer status, String keyword, Long pageNo,
                                                   Long pageSize) {
        orderService.requireById(orderId);
        return PageResult.of(page(orderId, status, keyword, pageNo, pageSize))
                .map(e -> new AdminRedeemCodeVo(e.getId(), mask(e.getCode()), status(e), e.getCardId(),
                        e.getUsedTime(), e.getInvalidReason()));
    }

    public PageResult<ChannelRedeemCodeVo> pageChannel(long channelId, long orderId, Integer status, String keyword,
                                                       Long pageNo, Long pageSize) {
        ChannelOrderEntity order = orderService.requireOwn(channelId, orderId);
        orderService.requirePaid(order);
        return PageResult.of(page(orderId, status, keyword, pageNo, pageSize))
                .map(e -> new ChannelRedeemCodeVo(mask(e.getCode()), status(e),
                        ChannelStatus.codeStatusName(status(e)),
                        e.getUsedTime() == null ? null : e.getUsedTime().toLocalDate().format(DATE),
                        e.getInvalidReason()));
    }

    private Page<RedeemCodeEntity> page(long orderId, Integer status, String keyword, Long pageNo, Long pageSize) {
        if (status != null && status != ChannelStatus.CODE_UNUSED && status != ChannelStatus.CODE_USED
                && status != ChannelStatus.CODE_VOID) {
            throw BizException.param("status 只能是 0 未使用 / 1 已使用 / 2 已作废");
        }
        String kw = cleanKeyword(keyword);
        return mapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(), new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getChannelOrderId, orderId)
                .eq(status != null, RedeemCodeEntity::getStatus, status)
                .like(kw != null, RedeemCodeEntity::getCode, kw)
                .orderByAsc(RedeemCodeEntity::getId));
    }

    // ===================== 导出（#48 工会端） =====================

    /** 导出文件：文件名 + 内容（完整码只在这里出现）。 */
    public record ExportFile(String filename, byte[] content) {
    }

    public ExportFile exportChannel(long channelId, long orderId) {
        ChannelOrderEntity order = orderService.requireOwn(channelId, orderId);
        orderService.requirePaid(order);
        List<RedeemCodeEntity> codes = mapper.selectList(new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getChannelOrderId, orderId)
                .orderByAsc(RedeemCodeEntity::getId));
        Workbook workbook = ExcelSupport.newWorkbook("兑换码", true);
        Sheet sheet = workbook.getSheetAt(0);
        int row = ExcelSupport.writeHeader(sheet, ExcelSupport.headerRow(sheet),
                List.of("序号", "兑换码", "兑换截止日", "状态", "备注"));
        int seq = 0;
        for (RedeemCodeEntity code : codes) {
            seq++;
            // 备注（invalid_reason）可空，用 Arrays.asList
            row = ExcelSupport.writeRow(sheet, row, Arrays.asList(seq, code.getCode(),
                    code.getExpireTime().toLocalDate(), ChannelStatus.codeStatusName(status(code)),
                    code.getInvalidReason()));
        }
        byte[] bytes = ExcelSupport.toBytes(workbook);
        String filename = "兑换码_" + order.getOrderNo() + "_" + ExcelSupport.timestamp() + ".xlsx";

        auditLog.log("redeem_export", "channel_order", orderId, null, Map.of("count", codes.size()),
                "工会经办人导出兑换码 " + codes.size() + " 个（单位 " + channelId + "）");
        // 5.10：兑换码已导出 → 短信通知工会经办人；receiver 只给脱敏手机号
        notifyService.sms(NOTIFY_REDEEM_EXPORTED, channelService.maskMobile(channelService.getById(channelId)),
                "【阳泉文旅卡】贵单位团购单 " + order.getOrderNo() + " 的兑换码已导出，共 " + codes.size()
                        + " 个，请妥善保管。",
                "channel_order", order.getOrderNo());
        log.info("兑换码导出 orderNo={} count={}", order.getOrderNo(), codes.size());
        return new ExportFile(filename, bytes);
    }

    // ===================== 兑换（#19 持卡人） =====================

    /**
     * 兑换事务：失败返回错误码而不是抛异常（见 {@link RedeemOutcome}），controller 负责转成 BizException。
     * 开卡失败（CardSpi 抛异常）会随事务回滚，码回到未使用。
     */
    @Transactional
    public RedeemOutcome redeem(String code, String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw BizException.param("requestId 必填");
        }
        String normalized = code == null ? "" : code.trim().toUpperCase();
        int length = codeLength();
        // 1. 格式
        if (normalized.length() != length || !normalized.chars().allMatch(c -> CODE_CHARSET.indexOf(c) >= 0)) {
            return RedeemOutcome.fail(ErrorCode.REDEEM_INVALID);
        }
        // 2. 存在
        RedeemCodeEntity entity = mapper.selectOne(new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getCode, normalized));
        if (entity == null) {
            return RedeemOutcome.fail(ErrorCode.REDEEM_INVALID);
        }
        // 3. 状态
        int current = status(entity);
        if (current == ChannelStatus.CODE_USED) {
            return RedeemOutcome.fail(ErrorCode.REDEEM_USED);
        }
        if (current == ChannelStatus.CODE_VOID) {
            return RedeemOutcome.fail(ErrorCode.REDEEM_VOID);
        }
        LocalDateTime now = Yq.now();
        // 4. 截止时间：过期则置为已作废（随事务提交）并返回 6003
        if (entity.getExpireTime() != null && now.isAfter(entity.getExpireTime())) {
            int voided = mapper.update(null, new LambdaUpdateWrapper<RedeemCodeEntity>()
                    .eq(RedeemCodeEntity::getId, entity.getId())
                    .eq(RedeemCodeEntity::getStatus, ChannelStatus.CODE_UNUSED)
                    .set(RedeemCodeEntity::getStatus, ChannelStatus.CODE_VOID)
                    .set(RedeemCodeEntity::getInvalidTime, now)
                    .set(RedeemCodeEntity::getInvalidReason, ChannelStatus.INVALID_REASON_EXPIRED));
            if (voided > 0) {
                auditLog.logSystem("redeem_expire", "redeem_code", entity.getId(), "兑换码过期作废（兑换时发现）");
            }
            return RedeemOutcome.fail(ErrorCode.REDEEM_EXPIRED);
        }
        // 5. 事务：先占码（条件更新，并发下只有一个人成功），再开卡
        int claimed = mapper.update(null, new LambdaUpdateWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getId, entity.getId())
                .eq(RedeemCodeEntity::getStatus, ChannelStatus.CODE_UNUSED)
                .set(RedeemCodeEntity::getStatus, ChannelStatus.CODE_USED)
                .set(RedeemCodeEntity::getUsedTime, now));
        if (claimed == 0) {
            RedeemCodeEntity latest = mapper.selectById(entity.getId());
            int latestStatus = latest == null ? ChannelStatus.CODE_VOID : status(latest);
            return RedeemOutcome.fail(latestStatus == ChannelStatus.CODE_USED ? ErrorCode.REDEEM_USED
                    : latestStatus == ChannelStatus.CODE_VOID ? ErrorCode.REDEEM_VOID : ErrorCode.REDEEM_EXPIRED);
        }
        long cardId = cardSpi.createPendingCardFromRedeem(entity.getChannelOrderId(), entity.getProductId());
        mapper.update(null, new LambdaUpdateWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getId, entity.getId())
                .set(RedeemCodeEntity::getCardId, cardId));
        auditLog.log("redeem", "redeem_code", entity.getId(), null,
                Map.of("cardId", cardId, "channelOrderId", entity.getChannelOrderId()), "兑换成功");
        CardBrief brief = cardSpi.findById(cardId).orElse(null);
        log.info("兑换成功 codeId={} cardId={}", entity.getId(), cardId);
        if (brief == null) {
            return RedeemOutcome.success(new RedeemCardVo(cardId, null, 0, null, null, null));
        }
        return RedeemOutcome.success(new RedeemCardVo(cardId, brief.cardNo(), brief.status(), brief.startDate(),
                brief.expireDate(), brief.realnameDeadline()));
    }

    // ===================== 到期作废（每日 02:30） =====================

    /** 超过兑换截止日仍未使用的码 → 已作废；状态条件即幂等，返回处理条数。 */
    @Transactional
    public int voidExpiredCodes() {
        LocalDateTime now = Yq.now();
        int voided = mapper.update(null, new LambdaUpdateWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getStatus, ChannelStatus.CODE_UNUSED)
                .lt(RedeemCodeEntity::getExpireTime, now)
                .set(RedeemCodeEntity::getStatus, ChannelStatus.CODE_VOID)
                .set(RedeemCodeEntity::getInvalidTime, now)
                .set(RedeemCodeEntity::getInvalidReason, ChannelStatus.INVALID_REASON_EXPIRED));
        if (voided > 0) {
            auditLog.logSystem("redeem_expire", "redeem_code", "job", "兑换码到期作废 " + voided + " 个");
        }
        log.info("兑换码到期作废任务处理 {} 个", voided);
        return voided;
    }

    // ===================== 内部 =====================

    /** 码长度：参数 redeem.length（默认 12），改动只影响新生成的码与兑换时的格式校验。 */
    private int codeLength() {
        return paramService.getInt(PARAM_LENGTH);
    }

    private String randomCode(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CODE_CHARSET.charAt(random.nextInt(CODE_CHARSET.length())));
        }
        return sb.toString();
    }

    /**
     * 插入 qty 个码；按 1,000 条一批用多行 INSERT，批内先去重；撞唯一键的码单独重生成后重试，最多 3 轮。
     * 返回实际插入数（= qty）。
     */
    private int insertCodes(ChannelOrderEntity order, int qty, String batchNo, LocalDateTime expireTime) {
        int length = codeLength();
        Set<String> codes = new LinkedHashSet<>();
        while (codes.size() < qty) {
            codes.add(codeSource.next(length));
        }
        int inserted = 0;
        List<String> pending = new ArrayList<>(codes);
        for (int round = 1; !pending.isEmpty(); round++) {
            List<String> collided = new ArrayList<>();
            for (List<String> batch : partition(pending, INSERT_BATCH_SIZE)) {
                try {
                    insertBatch(batch, order, batchNo, expireTime);
                    inserted += batch.size();
                } catch (DuplicateKeyException e) {
                    // 批里有与库里重复的码：逐行插入，撞键的收集起来重生成
                    for (String one : batch) {
                        try {
                            insertBatch(List.of(one), order, batchNo, expireTime);
                            inserted++;
                        } catch (DuplicateKeyException dup) {
                            log.warn("兑换码撞唯一键，重新生成");
                            collided.add(one);
                        }
                    }
                }
            }
            if (collided.isEmpty()) {
                break;
            }
            if (round >= MAX_REGENERATE_ROUNDS) {
                throw new BizException(ErrorCode.SYSTEM, "兑换码生成冲突，请重试");
            }
            Set<String> regenerated = new LinkedHashSet<>();
            while (regenerated.size() < collided.size()) {
                regenerated.add(codeSource.next(length));
            }
            pending = new ArrayList<>(regenerated);
        }
        return inserted;
    }

    private void insertBatch(List<String> codes, ChannelOrderEntity order, String batchNo, LocalDateTime expireTime) {
        StringBuilder sql = new StringBuilder("INSERT INTO t_redeem_code (code, channel_order_id, product_id, batch_no,"
                + " status, expire_time, create_time) VALUES ");
        List<Object> args = new ArrayList<>(codes.size() * 7);
        LocalDateTime now = Yq.now();
        for (int i = 0; i < codes.size(); i++) {
            sql.append(i == 0 ? "(?, ?, ?, ?, 0, ?, ?)" : ", (?, ?, ?, ?, 0, ?, ?)");
            args.add(codes.get(i));
            args.add(order.getId());
            args.add(order.getProductId());
            args.add(batchNo);
            args.add(expireTime);
            args.add(now);
        }
        // 多行 INSERT 走 JdbcTemplate（Mapper 只负责单行 CRUD）
        jdbc.update(sql.toString(), args.toArray());
    }

    private static <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return parts;
    }

    private int countByOrder(long orderId) {
        Long n = mapper.selectCount(new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getChannelOrderId, orderId));
        return n == null ? 0 : n.intValue();
    }

    /** 批次号 P + yyyyMMddHHmmss（同一秒重复生成加序号），≤ 20 字符。 */
    private String nextBatchNo() {
        String base = "P" + Yq.now().format(BATCH_STAMP);
        String batchNo = base;
        int seq = 2;
        while (mapper.selectCount(new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getBatchNo, batchNo)) > 0) {
            batchNo = base + "-" + seq++;
        }
        return batchNo;
    }

    /** 截止日：入参 yyyy-MM-dd；没传读参数 redeem.expire_default（next-year-MM-dd 或 yyyy-MM-dd），兜底次年 03-31。 */
    private LocalDate resolveExpireDate(String input) {
        LocalDate date;
        boolean explicit = input != null && !input.isBlank();
        if (explicit) {
            try {
                date = LocalDate.parse(input.trim());
            } catch (DateTimeParseException e) {
                throw BizException.param("redeemExpireDate 格式错误，应为 yyyy-MM-dd");
            }
        } else {
            date = defaultExpireDate();
        }
        if (date.isBefore(Yq.today())) {
            throw BizException.param("兑换截止日不能早于今天");
        }
        return date;
    }

    private LocalDate defaultExpireDate() {
        String raw = paramService.get(PARAM_EXPIRE_DEFAULT).trim();
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ignored) {
            // 不是 yyyy-MM-dd 字面量，继续按 next-year-MM-dd 解析
        }
        if (raw.startsWith(EXPIRE_NEXT_YEAR_PREFIX)) {
            try {
                return MonthDay.parse("--" + raw.substring(EXPIRE_NEXT_YEAR_PREFIX.length()))
                        .atYear(Yq.today().getYear() + 1);
            } catch (DateTimeParseException ignored) {
                // 落到兜底
            }
        }
        log.warn("参数 {} 的值 {} 无法解析，按次年 03-31 兜底", PARAM_EXPIRE_DEFAULT, raw);
        return LocalDate.of(Yq.today().getYear() + 1, 3, 31);
    }

    /** 掩码：前 2 位 + **** + 后 2 位。 */
    static String mask(String code) {
        if (code == null || code.length() < 5) {
            return "****";
        }
        return code.substring(0, 2) + "****" + code.substring(code.length() - 2);
    }

    /** 关键字去掉通配符（页面只显示掩码，经办人可能按前 2 位 / 后 2 位搜）。 */
    private static String cleanKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }
        String kw = keyword.replace("*", "").replace("%", "").replace("_", "").trim();
        if (kw.isEmpty()) {
            return null;
        }
        return kw.length() > 32 ? kw.substring(0, 32) : kw;
    }

    private static int status(RedeemCodeEntity e) {
        return e.getStatus() == null ? ChannelStatus.CODE_VOID : e.getStatus();
    }
}
