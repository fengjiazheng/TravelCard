package cn.yqcard.channel.order;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.order.dto.AdminCreateChannelOrderCmd;
import cn.yqcard.channel.order.dto.ChannelInvoiceCmd;
import cn.yqcard.channel.order.dto.CreateChannelOrderCmd;
import cn.yqcard.channel.order.dto.PayConfirmCmd;
import cn.yqcard.channel.order.vo.ChannelOrderActionVo;
import cn.yqcard.channel.order.vo.ChannelOrderDetailVo;
import cn.yqcard.channel.order.vo.ChannelOrderItemVo;
import cn.yqcard.channel.order.vo.ChannelOrderPageVo;
import cn.yqcard.channel.order.vo.ChannelOrderProgressVo;
import cn.yqcard.channel.order.vo.ChannelInfoVo;
import cn.yqcard.channel.order.vo.CodesSummaryVo;
import cn.yqcard.channel.order.vo.PayAccountVo;
import cn.yqcard.channel.registry.ChannelEntity;
import cn.yqcard.channel.registry.ChannelService;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 团购单：工会端保存草稿 → 上传合同 → 提交（待付款）→ 开票信息；运营后台代下单 → 收款确认（执行中）；进度查询。
 *
 * <p>单价按工会阶梯价由服务端匹配（{@link ProductSpi#listPriceRules}，channelType=1）：
 * 取启用、minQty ≤ 卡量 ≤ maxQty（0 不限）的规则里 minQty 最大的一条。
 * 幂等以自然幂等为主：提交 / 收款确认用条件更新；下单草稿重试会多一张草稿（本期可接受，不为此引入新表）。
 */
@Slf4j
@Service
public class ChannelOrderService {
    private static final String PAY_ACCOUNT_PARAM = "pay.company_account";
    private static final int URL_MAX = 512;
    private static final int TITLE_MAX = 128;
    private static final int TAX_NO_MAX = 32;
    private static final int REMARK_MAX = 255;
    private static final Pattern TAX_NO_15 = Pattern.compile("^[0-9A-Z]{15}$");
    private static final Pattern TAX_NO_18 = Pattern.compile("^[0-9A-Z]{18}$");
    private static final Pattern TAX_NO_20 = Pattern.compile("^[0-9A-Z]{20}$");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ChannelOrderMapper mapper;
    private final ChannelService channelService;
    private final ProductSpi productSpi;
    private final ParamService paramService;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLog;

    public ChannelOrderService(ChannelOrderMapper mapper, ChannelService channelService, ProductSpi productSpi,
                               ParamService paramService, ObjectMapper objectMapper, JdbcTemplate jdbc,
                               AuditLogService auditLog) {
        this.mapper = mapper;
        this.channelService = channelService;
        this.productSpi = productSpi;
        this.paramService = paramService;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.auditLog = auditLog;
    }

    // ===================== 给同模块其他子包用的公开方法 =====================

    public Optional<ChannelOrderEntity> findById(long orderId) {
        return Optional.ofNullable(mapper.selectById(orderId));
    }

    /** 后台端：按 id 取。不存在 → 1001「团购单不存在」。 */
    public ChannelOrderEntity requireById(long orderId) {
        return findById(orderId).orElseThrow(() -> BizException.param("团购单不存在"));
    }

    /** 工会端：本单位团购单。不存在 → 1001「团购单不存在」；非本单位 → 2002。 */
    public ChannelOrderEntity requireOwn(long channelId, long orderId) {
        ChannelOrderEntity order = requireById(orderId);
        if (!Objects.equals(order.getChannelId(), channelId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return order;
    }

    /** 执行中才能发放（生成兑换码 / 导入名单）。 */
    public ChannelOrderEntity requireExecuting(ChannelOrderEntity order) {
        int status = status(order);
        if (status == ChannelStatus.ORDER_EXECUTING) {
            return order;
        }
        if (status == ChannelStatus.ORDER_CANCELLED) {
            throw BizException.param("团购单已取消");
        }
        throw BizException.param("团购单尚未付款确认，暂不能执行该操作");
    }

    /** 已付款确认（执行中 / 已完成）才能导出 / 看进度。 */
    public ChannelOrderEntity requirePaid(ChannelOrderEntity order) {
        int status = status(order);
        if (status == ChannelStatus.ORDER_EXECUTING || status == ChannelStatus.ORDER_FINISHED) {
            return order;
        }
        throw BizException.param("团购单未付款确认");
    }

    /** 发放模式校验：不一致 → 1001。 */
    public void requireDeliverMode(ChannelOrderEntity order, int deliverMode) {
        if (deliverMode(order) == deliverMode) {
            return;
        }
        throw BizException.param(deliverMode == ChannelStatus.DELIVER_ROSTER
                ? "该团购单为兑换码模式，不支持名单导入"
                : "该团购单为名单开卡模式，不支持生成兑换码");
    }

    /** 名单导入每成功开一张卡 +1（统计冗余列）。 */
    @Transactional
    public void addActivatedCount(long orderId, int delta) {
        mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .setSql("activated_count = GREATEST(activated_count + " + delta + ", 0)"));
    }

    /** 兑换码生成时回写兑换截止日（已有时不改）。 */
    @Transactional
    public void setRedeemExpireDateIfAbsent(long orderId, LocalDate date) {
        mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .isNull(ChannelOrderEntity::getRedeemExpireDate)
                .set(ChannelOrderEntity::getRedeemExpireDate, date));
    }

    // ===================== 工会端 =====================

    /** #41 保存草稿（待提交，来源 = 工会 H5 自助下单，对公转账）。 */
    @Transactional
    public ChannelOrderEntity createDraft(long channelId, CreateChannelOrderCmd cmd) {
        requireRequestId(cmd.requestId());
        int cardQty = requireCardQty(cmd.cardQty());
        int deliverMode = requireDeliverModeValue(cmd.deliverMode());
        long productId = resolveProductId(cmd.productId());
        ChannelEntity channel = requireEnabledChannel(channelId);
        PriceRuleBrief rule = matchUnitPrice(productId, cardQty);

        ChannelOrderEntity order = newOrder(channel, productId, cardQty, deliverMode, rule);
        order.setSource(ChannelStatus.SOURCE_H5);
        order.setStatus(ChannelStatus.ORDER_DRAFT);
        insertWithOrderNo(order);
        log.info("工会下单草稿 orderNo={} channelId={} cardQty={} unitPrice={}",
                order.getOrderNo(), channelId, cardQty, order.getUnitPrice());
        return order;
    }

    /** #42 提交：必须待提交且已上传合同 → 条件更新 0→1。 */
    @Transactional
    public ChannelOrderEntity submit(long channelId, long orderId, String requestId) {
        requireRequestId(requestId);
        ChannelOrderEntity order = requireOwn(channelId, orderId);
        int status = status(order);
        if (status == ChannelStatus.ORDER_CANCELLED) {
            throw BizException.param("团购单已取消");
        }
        if (status != ChannelStatus.ORDER_DRAFT) {
            throw BizException.param("团购单已提交，请勿重复提交");
        }
        if (isBlank(order.getContractFileUrl())) {
            throw BizException.param("请先上传盖章合同");
        }
        int updated = mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .eq(ChannelOrderEntity::getStatus, ChannelStatus.ORDER_DRAFT)
                .set(ChannelOrderEntity::getStatus, ChannelStatus.ORDER_PENDING_PAY));
        if (updated == 0) {
            throw BizException.param("团购单已提交，请勿重复提交");
        }
        order.setStatus(ChannelStatus.ORDER_PENDING_PAY);
        log.info("团购单已提交 orderNo={}", order.getOrderNo());
        return order;
    }

    /** #43 盖章合同：待提交 / 待付款时可上传或替换。 */
    @Transactional
    public ChannelOrderEntity uploadContract(long channelId, long orderId, String fileUrl) {
        if (isBlank(fileUrl)) {
            throw BizException.param("fileUrl 必填");
        }
        if (fileUrl.length() > URL_MAX) {
            throw BizException.param("fileUrl 不能超过 512 个字符");
        }
        ChannelOrderEntity order = requireOwn(channelId, orderId);
        requireEditable(order, "付款确认后不可替换合同");
        mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .set(ChannelOrderEntity::getContractFileUrl, fileUrl.trim()));
        order.setContractFileUrl(fileUrl.trim());
        return order;
    }

    /** #44 开票信息：未开票时可填。 */
    @Transactional
    public ChannelOrderEntity saveInvoice(long channelId, long orderId, ChannelInvoiceCmd cmd) {
        String title = cmd.invoiceTitle() == null ? "" : cmd.invoiceTitle().trim();
        if (title.isEmpty()) {
            throw BizException.param("invoiceTitle 必填");
        }
        if (title.length() > TITLE_MAX) {
            throw BizException.param("发票抬头不能超过 128 个字符");
        }
        String taxNo = cmd.invoiceTaxNo() == null ? "" : cmd.invoiceTaxNo().trim().toUpperCase();
        if (!isValidTaxNo(taxNo)) {
            throw BizException.param("税号格式错误（应为 15 / 18 / 20 位）");
        }
        Integer type = cmd.invoiceType();
        if (type == null || (type != ChannelStatus.INVOICE_SPECIAL && type != ChannelStatus.INVOICE_NORMAL)) {
            throw BizException.param("票种只能是 1 专票 / 2 普票");
        }
        ChannelOrderEntity order = requireOwn(channelId, orderId);
        if (status(order) == ChannelStatus.ORDER_CANCELLED) {
            throw BizException.param("团购单已取消");
        }
        // 未开票时可填 / 可改；财务开票后经办端只读
        if (invoiceStatus(order) == ChannelStatus.INVOICE_ISSUED) {
            throw BizException.param("发票已开具，不能修改开票信息");
        }
        mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .set(ChannelOrderEntity::getInvoiceTitle, title)
                .set(ChannelOrderEntity::getInvoiceTaxNo, taxNo)
                .set(ChannelOrderEntity::getInvoiceType, type));
        order.setInvoiceTitle(title);
        order.setInvoiceTaxNo(taxNo);
        order.setInvoiceType(type);
        return order;
    }

    /** #39 本单位团购单（创建时间倒序）+ 单位卡片。 */
    public ChannelOrderPageVo pageOwn(long channelId, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        Page<ChannelOrderEntity> page = mapper.selectPage(query.toPage(),
                new LambdaQueryWrapper<ChannelOrderEntity>()
                        .eq(ChannelOrderEntity::getChannelId, channelId)
                        .orderByDesc(ChannelOrderEntity::getCreateTime)
                        .orderByDesc(ChannelOrderEntity::getId));
        ChannelEntity channel = channelService.getById(channelId);
        ChannelInfoVo info = new ChannelInfoVo(channelId, channel.getChannelName(),
                channel.getContactName() == null ? "" : Yq.Masks.name(channel.getContactName()));
        List<ChannelOrderItemVo> list = page.getRecords().stream().map(this::toItemVo).toList();
        return new ChannelOrderPageVo(info, list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    /** #40 详情：全部字段 + 收款账户。 */
    public ChannelOrderDetailVo detail(long channelId, long orderId) {
        return toDetailVo(requireOwn(channelId, orderId));
    }

    /** #45 进度：实时统计 t_card / t_redeem_code。 */
    public ChannelOrderProgressVo progress(long channelId, long orderId) {
        ChannelOrderEntity order = requireOwn(channelId, orderId);
        requirePaid(order);
        Map<String, Object> cards = jdbc.queryForMap(
                "SELECT COUNT(*) AS total_cnt,"
                        + " COALESCE(SUM(status IN (1, 2, 3, 5)), 0) AS activated_cnt,"
                        + " COALESCE(SUM(status IN (4, 6)), 0) AS void_cnt,"
                        + " COALESCE(SUM(verify_count), 0) AS verify_cnt"
                        + " FROM t_card WHERE channel_order_id = ?", orderId);
        Map<String, Object> codes = jdbc.queryForMap(
                "SELECT COALESCE(SUM(status = 0), 0) AS unused_cnt, COALESCE(SUM(status = 1), 0) AS used_cnt,"
                        + " COALESCE(SUM(status = 2), 0) AS invalid_cnt"
                        + " FROM t_redeem_code WHERE channel_order_id = ?", orderId);
        int cardQty = cardQty(order);
        long activated = number(cards, "activated_cnt");
        long voided = number(cards, "void_cnt");
        // unactivatedCount = 卡量 − 已激活 − 已作废（含未兑换 / 未开卡 + 待实名）
        long unactivated = Math.max(cardQty - activated - voided, 0);
        BigDecimal rate = cardQty == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(activated).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(cardQty), 1, RoundingMode.HALF_UP);
        return new ChannelOrderProgressVo(cardQty, activated, voided, unactivated, number(cards, "verify_cnt"),
                rate, order.getRedeemExpireDate(),
                new CodesSummaryVo(number(codes, "unused_cnt"), number(codes, "used_cnt"), number(codes, "invalid_cnt")));
    }

    // ===================== 后台 =====================

    /** #88 代下单：来源 = 运营后台代下单，状态 = 待付款。 */
    @Transactional
    public ChannelOrderEntity createByAdmin(AdminCreateChannelOrderCmd cmd, AdminPrincipal admin) {
        requireRequestId(cmd.requestId());
        if (cmd.channelId() == null) {
            throw BizException.param("channelId 必填");
        }
        if (cmd.productId() == null) {
            throw BizException.param("productId 必填");
        }
        int cardQty = requireCardQty(cmd.cardQty());
        int deliverMode = requireDeliverModeValue(cmd.deliverMode());
        String contractUrl = optionalUrl(cmd.contractFileUrl(), "contractFileUrl");
        String remark = optionalRemark(cmd.remark());
        long productId = resolveProductId(cmd.productId());
        ChannelEntity channel = requireEnabledChannel(cmd.channelId());
        PriceRuleBrief rule = matchUnitPrice(productId, cardQty);

        ChannelOrderEntity order = newOrder(channel, productId, cardQty, deliverMode, rule);
        order.setSource(ChannelStatus.SOURCE_ADMIN);
        order.setStatus(ChannelStatus.ORDER_PENDING_PAY);
        order.setContractFileUrl(contractUrl);
        order.setRemark(remark);
        insertWithOrderNo(order);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("orderNo", order.getOrderNo());
        after.put("channelId", order.getChannelId());
        after.put("channelName", order.getChannelName());
        after.put("cardQty", cardQty);
        after.put("unitPrice", order.getUnitPrice());
        after.put("totalAmount", order.getTotalAmount());
        after.put("deliverMode", deliverMode);
        auditLog.log("channel_order_create", "channel_order", order.getId(), null, after,
                "运营代下单：" + order.getOrderNo());
        log.info("运营代下单 orderNo={} by={} cardQty={} unitPrice={}",
                order.getOrderNo(), admin == null ? "" : admin.account(), cardQty, order.getUnitPrice());
        return order;
    }

    /** #89 收款确认：只有待付款能确认（否则 7002）→ 执行中；写审计。 */
    @Transactional
    public ChannelOrderEntity payConfirm(long orderId, PayConfirmCmd cmd) {
        ChannelOrderEntity order = requireById(orderId);
        if (status(order) != ChannelStatus.ORDER_PENDING_PAY) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED,
                    "团购单当前为「" + ChannelStatus.orderStatusName(status(order)) + "」，不能确认收款");
        }
        LocalDateTime payTime = parsePayTime(cmd.payTime());
        BigDecimal payAmount = cmd.payAmount();
        if (payAmount == null || payAmount.signum() <= 0) {
            throw BizException.param("实收金额必填且需大于 0");
        }
        if (payAmount.scale() > 2) {
            payAmount = payAmount.setScale(2, RoundingMode.HALF_UP);
        }
        String voucher = optionalUrl(cmd.voucherUrl(), "voucherUrl");
        String remark = remarkWithDiff(order, payAmount);

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", status(order));
        before.put("payStatus", payStatus(order));
        int updated = mapper.update(null, new LambdaUpdateWrapper<ChannelOrderEntity>()
                .eq(ChannelOrderEntity::getId, orderId)
                .eq(ChannelOrderEntity::getStatus, ChannelStatus.ORDER_PENDING_PAY)
                .set(ChannelOrderEntity::getPayStatus, ChannelStatus.PAY_CONFIRMED)
                .set(ChannelOrderEntity::getPayTime, payTime)
                .set(ChannelOrderEntity::getPayAmount, payAmount)
                .set(ChannelOrderEntity::getPayVoucher, voucher)
                .set(ChannelOrderEntity::getRemark, remark)
                .set(ChannelOrderEntity::getStatus, ChannelStatus.ORDER_EXECUTING));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "团购单状态已变更，不能确认收款");
        }
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", ChannelStatus.ORDER_EXECUTING);
        after.put("payStatus", ChannelStatus.PAY_CONFIRMED);
        after.put("payAmount", payAmount);
        after.put("payTime", payTime.format(DATE_TIME));
        auditLog.log("channel_pay_confirm", "channel_order", orderId, before, after,
                "团购单收款确认：" + order.getOrderNo() + "，实收 " + payAmount.toPlainString());
        log.info("团购单收款确认 orderNo={} payAmount={}", order.getOrderNo(), payAmount);
        order.setPayStatus(ChannelStatus.PAY_CONFIRMED);
        order.setPayTime(payTime);
        order.setPayAmount(payAmount);
        order.setPayVoucher(voucher);
        order.setRemark(remark);
        order.setStatus(ChannelStatus.ORDER_EXECUTING);
        return order;
    }

    // ===================== 内部 =====================

    private ChannelOrderEntity newOrder(ChannelEntity channel, long productId, int cardQty, int deliverMode,
                                        PriceRuleBrief rule) {
        ChannelOrderEntity order = new ChannelOrderEntity();
        order.setChannelId(channel.getId());
        order.setChannelName(channel.getChannelName());
        order.setProductId(productId);
        order.setCardQty(cardQty);
        BigDecimal unitPrice = rule.price().setScale(2, RoundingMode.HALF_UP);
        order.setUnitPrice(unitPrice);
        order.setTotalAmount(unitPrice.multiply(BigDecimal.valueOf(cardQty)));
        order.setDeliverMode(deliverMode);
        order.setPayType(ChannelStatus.PAY_TYPE_TRANSFER);
        order.setPayStatus(ChannelStatus.PAY_UNPAID);
        order.setInvoiceType(ChannelStatus.INVOICE_SPECIAL);
        order.setInvoiceStatus(ChannelStatus.INVOICE_NOT_ISSUED);
        order.setActivatedCount(0);
        return order;
    }

    /** 插入；单号撞 uk_order_no 时换一个单号重试一次。 */
    private void insertWithOrderNo(ChannelOrderEntity order) {
        order.setOrderNo(Yq.OrderNos.next("GH"));
        try {
            mapper.insert(order);
        } catch (DuplicateKeyException e) {
            log.warn("团购单号 {} 撞唯一键，换号重试", order.getOrderNo());
            order.setOrderNo(Yq.OrderNos.next("GH"));
            mapper.insert(order);
        }
    }

    private ChannelEntity requireEnabledChannel(long channelId) {
        ChannelEntity channel = channelService.getById(channelId);
        if (!channelService.isEnabled(channel)) {
            throw BizException.param("工会单位已停用");
        }
        return channel;
    }

    /** 产品：请求里带了以它为准；没带取第一个上架产品（本期只有一个）。 */
    private long resolveProductId(Long productId) {
        long pid;
        if (productId != null) {
            pid = productId;
        } else {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM t_card_product WHERE status = 1 ORDER BY sort, id LIMIT 1", Long.class);
            if (ids.isEmpty()) {
                throw BizException.param("暂无上架的卡产品");
            }
            pid = ids.get(0);
        }
        Optional<ProductBrief> product = productSpi.getProduct(pid);
        if (product.isEmpty()) {
            throw BizException.param("卡产品不存在");
        }
        if (product.get().status() != 1) {
            throw BizException.param("卡产品已下架");
        }
        return pid;
    }

    /** 工会阶梯价：启用、minQty ≤ 卡量 ≤ maxQty（0 不限）的规则里取 minQty 最大的一条。 */
    public PriceRuleBrief matchUnitPrice(long productId, int cardQty) {
        return productSpi.listPriceRules(productId, ChannelStatus.PRICE_CHANNEL_TYPE_UNION).stream()
                .filter(r -> r.status() == 1 && r.minQty() <= cardQty && (r.maxQty() == 0 || cardQty <= r.maxQty()))
                .max(Comparator.comparingInt(PriceRuleBrief::minQty))
                .orElseThrow(() -> BizException.param("该卡量暂无可用的工会价"));
    }

    private static void requireRequestId(String requestId) {
        if (isBlank(requestId)) {
            throw BizException.param("requestId 必填");
        }
    }

    private static int requireCardQty(Integer cardQty) {
        if (cardQty == null || cardQty < 1 || cardQty > ChannelStatus.MAX_CARD_QTY) {
            throw BizException.param("卡量需为 1~200,000 的整数");
        }
        return cardQty;
    }

    private static int requireDeliverModeValue(Integer deliverMode) {
        if (deliverMode == null || (deliverMode != ChannelStatus.DELIVER_CODE
                && deliverMode != ChannelStatus.DELIVER_ROSTER)) {
            throw BizException.param("发放模式只能是 1 兑换码 / 2 名单开卡");
        }
        return deliverMode;
    }

    /** 待提交 / 待付款可替换合同；执行中、已完成后不可；已取消不可。 */
    private static void requireEditable(ChannelOrderEntity order, String lockedMessage) {
        int status = status(order);
        if (status == ChannelStatus.ORDER_CANCELLED) {
            throw BizException.param("团购单已取消");
        }
        if (status != ChannelStatus.ORDER_DRAFT && status != ChannelStatus.ORDER_PENDING_PAY) {
            throw BizException.param(lockedMessage);
        }
    }

    private static boolean isValidTaxNo(String taxNo) {
        return taxNo.length() <= TAX_NO_MAX
                && (TAX_NO_15.matcher(taxNo).matches() || TAX_NO_18.matcher(taxNo).matches()
                || TAX_NO_20.matcher(taxNo).matches());
    }

    /** 收款时间：yyyy-MM-dd HH:mm:ss / ISO / yyyy-MM-dd（按当天 00:00:00）。 */
    private static LocalDateTime parsePayTime(String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            throw BizException.param("payTime 必填");
        }
        try {
            return LocalDateTime.parse(v, DATE_TIME);
        } catch (DateTimeParseException ignored) {
            // 继续尝试其他格式
        }
        try {
            return LocalDateTime.parse(v);
        } catch (DateTimeParseException ignored) {
            // 继续尝试其他格式
        }
        try {
            return LocalDate.parse(v).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw BizException.param("payTime 格式错误，应为 yyyy-MM-dd HH:mm:ss");
        }
    }

    private static String optionalUrl(String value, String field) {
        if (isBlank(value)) {
            return null;
        }
        String v = value.trim();
        if (v.length() > URL_MAX) {
            throw BizException.param(field + " 不能超过 512 个字符");
        }
        return v;
    }

    private static String optionalRemark(String value) {
        if (isBlank(value)) {
            return null;
        }
        String v = value.trim();
        if (v.length() > REMARK_MAX) {
            throw BizException.param("remark 不能超过 255 个字符");
        }
        return v;
    }

    /** 实收与订单金额不符时在备注追加差额（文档 5.13 #17：差额由商务处理，系统不调卡量）。 */
    private static String remarkWithDiff(ChannelOrderEntity order, BigDecimal payAmount) {
        BigDecimal diff = payAmount.subtract(order.getTotalAmount() == null ? BigDecimal.ZERO : order.getTotalAmount());
        if (diff.signum() == 0) {
            return order.getRemark();
        }
        String note = "实收差额 " + diff.abs().toPlainString() + " 元（" + (diff.signum() > 0 ? "多收" : "少收") + "）";
        String remark = order.getRemark() == null || order.getRemark().isBlank() ? note : order.getRemark() + "；" + note;
        return remark.length() > REMARK_MAX ? remark.substring(0, REMARK_MAX) : remark;
    }

    private PayAccountVo payAccount() {
        try {
            String json = paramService.get(PAY_ACCOUNT_PARAM);
            return json == null || json.isBlank() ? null : objectMapper.readValue(json, PayAccountVo.class);
        } catch (Exception e) {
            log.warn("系统参数 {} 解析失败：{}", PAY_ACCOUNT_PARAM, e.getMessage());
            return null;
        }
    }

    private ChannelOrderItemVo toItemVo(ChannelOrderEntity order) {
        int status = status(order);
        int deliverMode = deliverMode(order);
        return new ChannelOrderItemVo(order.getId(), order.getOrderNo(), order.getCreateTime(), cardQty(order),
                order.getUnitPrice(), order.getTotalAmount(), status, ChannelStatus.orderStatusName(status),
                deliverMode, ChannelStatus.deliverModeName(deliverMode), source(order),
                ChannelStatus.sourceName(source(order)), actions(status, deliverMode));
    }

    /** 文档 4.3 G0a：各状态下工会端可做的操作。 */
    static List<ChannelOrderActionVo> actions(int status, int deliverMode) {
        List<ChannelOrderActionVo> actions = new ArrayList<>();
        switch (status) {
            case ChannelStatus.ORDER_DRAFT -> actions.add(new ChannelOrderActionVo("continue", "继续填写"));
            case ChannelStatus.ORDER_PENDING_PAY -> {
                actions.add(new ChannelOrderActionVo("pay-info", "查看收款信息"));
                actions.add(new ChannelOrderActionVo("contract", "上传 / 替换合同"));
            }
            case ChannelStatus.ORDER_EXECUTING -> {
                actions.add(new ChannelOrderActionVo("progress", "进度与对账"));
                if (deliverMode == ChannelStatus.DELIVER_CODE) {
                    actions.add(new ChannelOrderActionVo("codes", "兑换码"));
                } else if (deliverMode == ChannelStatus.DELIVER_ROSTER) {
                    actions.add(new ChannelOrderActionVo("import", "名单导入"));
                }
            }
            case ChannelStatus.ORDER_FINISHED -> actions.add(new ChannelOrderActionVo("statement", "下载对账单"));
            default -> {
                // 已取消：只读
            }
        }
        return actions;
    }

    private ChannelOrderDetailVo toDetailVo(ChannelOrderEntity o) {
        int status = status(o);
        int deliverMode = deliverMode(o);
        int source = source(o);
        int payStatus = payStatus(o);
        int invoiceType = o.getInvoiceType() == null ? ChannelStatus.INVOICE_SPECIAL : o.getInvoiceType();
        return new ChannelOrderDetailVo(o.getId(), o.getOrderNo(), o.getChannelId(), o.getChannelName(),
                o.getProductId(), cardQty(o), o.getUnitPrice(), o.getTotalAmount(), deliverMode,
                ChannelStatus.deliverModeName(deliverMode), source, ChannelStatus.sourceName(source), status,
                ChannelStatus.orderStatusName(status),
                o.getPayType() == null ? ChannelStatus.PAY_TYPE_TRANSFER : o.getPayType(), payStatus,
                ChannelStatus.payStatusName(payStatus), o.getPayTime(), o.getPayAmount(), o.getPayVoucher(),
                o.getContractFileUrl(), o.getInvoiceTitle(), o.getInvoiceTaxNo(), invoiceType,
                ChannelStatus.invoiceTypeName(invoiceType), invoiceStatus(o), o.getRedeemExpireDate(),
                o.getActivatedCount() == null ? 0 : o.getActivatedCount(), o.getRemark(), o.getCreateTime(),
                o.getUpdateTime(), payAccount());
    }

    private static int status(ChannelOrderEntity o) {
        return o.getStatus() == null ? ChannelStatus.ORDER_CANCELLED : o.getStatus();
    }

    private static int deliverMode(ChannelOrderEntity o) {
        return o.getDeliverMode() == null ? ChannelStatus.DELIVER_CODE : o.getDeliverMode();
    }

    private static int source(ChannelOrderEntity o) {
        return o.getSource() == null ? ChannelStatus.SOURCE_H5 : o.getSource();
    }

    private static int payStatus(ChannelOrderEntity o) {
        return o.getPayStatus() == null ? ChannelStatus.PAY_UNPAID : o.getPayStatus();
    }

    private static int invoiceStatus(ChannelOrderEntity o) {
        return o.getInvoiceStatus() == null ? ChannelStatus.INVOICE_NOT_ISSUED : o.getInvoiceStatus();
    }

    private static int cardQty(ChannelOrderEntity o) {
        return o.getCardQty() == null ? 0 : o.getCardQty();
    }

    private static long number(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
