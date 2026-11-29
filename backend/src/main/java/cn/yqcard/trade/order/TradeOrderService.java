package cn.yqcard.trade.order;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.PriceRuleBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.order.dto.TradeOrderDtos.CreateOrderReq;import cn.yqcard.trade.order.vo.TradeOrderVos.ActionVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.CreatedOrderVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.InvoiceVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.OrderCardVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.OrderDetailVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.OrderListVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.RefundVo;
import cn.yqcard.trade.product.PriceRuleEntity;
import cn.yqcard.trade.product.PriceRuleMapper;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 用户端订单：#4 下单（库存原子扣减 + t_order_ext）、#6 我的订单、#7 订单详情、#9 补差价下单、#16 续费下单。
 * t_order 只经 {@link OrderService} 写；只读查询用 JdbcTemplate。
 */
@Service
public class TradeOrderService {
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String STATUS_PENDING_REALNAME = "pending_realname";
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_REFUNDED = "refunded";
    /** 订单的「主卡」状态：本订单下未作废的第一张卡；续费 / 补差价订单取 ext.card_id 对应的卡。 */
    private static final String PRIMARY_CARD_STATUS = "COALESCE((SELECT c.status FROM t_card c WHERE c.order_id = o.id "
            + "AND c.status <> 6 ORDER BY c.seq_no LIMIT 1), (SELECT c.status FROM t_card c WHERE c.id = x.card_id))";
    private static final String TABLES = " FROM t_order o JOIN t_order_ext x ON x.order_id = o.id WHERE o.user_id = :userId";
    private static final String SELECT_BASE = "SELECT o.id, o.order_no, o.create_time, o.pay_time, o.status, o.pay_amount, "
            + "o.biz_type AS order_biz_type, x.id AS ext_id, x.biz_type, x.product_id, x.price_rule_id, x.channel_type, "
            + "x.card_qty, x.card_id, x.refund_type, x.refund_status, x.refund_amount, x.refund_reason, "
            + "x.refund_apply_time, x.refund_finish_time, x.invoice_type, x.invoice_title, x.invoice_tax_no, "
            + PRIMARY_CARD_STATUS + " AS card_status" + TABLES;

    private final OrderService orderService;
    private final OrderExtMapper extMapper;
    private final PriceRuleMapper ruleMapper;
    private final ProductSpi productSpi;
    private final CardSpi cardSpi;
    private final TradeStockService stockService;
    private final ParamService paramService;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final TradeRequestIds requestIds = new TradeRequestIds();

    public TradeOrderService(OrderService orderService, OrderExtMapper extMapper, PriceRuleMapper ruleMapper,
                             ProductSpi productSpi, CardSpi cardSpi, TradeStockService stockService,
                             ParamService paramService, JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.orderService = orderService;
        this.extMapper = extMapper;
        this.ruleMapper = ruleMapper;
        this.productSpi = productSpi;
        this.cardSpi = cardSpi;
        this.stockService = stockService;
        this.paramService = paramService;
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    // ---------- #4 下单 ----------

    /** 校验顺序命中即停（msg 可直接展示）；库存扣减与建单在同一事务。 */
    @Transactional
    public CreatedOrderVo create(long userId, String openid, CreateOrderReq req) {
        String repeated = requestIds.get(req.requestId());
        if (repeated != null) {
            return ofOrder(repeated, null);
        }
        if (!Boolean.TRUE.equals(req.noRefundConfirmed())) {
            throw BizException.param("请先阅读并知悉：卡开出后不支持退款");
        }
        int qty = req.qty() == null ? 0 : req.qty();
        if (qty < 1 || qty > 2) {
            throw BizException.param("购买数量须为 1~2 张");
        }
        if (isBlank(req.requestId())) {
            throw BizException.param("requestId 必填");
        }
        int invoiceType = req.invoiceType() == null ? 1 : req.invoiceType();
        if (invoiceType == 2 && (isBlank(req.invoiceTitle()) || isBlank(req.invoiceTaxNo()))) {
            throw BizException.param("单位发票须填写抬头与税号");
        }
        if (req.productId() == null || req.priceRuleId() == null) {
            throw BizException.param("productId、priceRuleId 必填");
        }
        // 1 产品
        ProductBrief product = productSpi.getProduct(req.productId()).filter(p -> p.status() == 1)
                .orElseThrow(() -> BizException.param("该产品已下架"));
        // 2 价格规则
        PriceRuleBrief rule = productSpi.getPriceRule(req.priceRuleId()).filter(r -> r.productId() == product.id())
                .orElseThrow(() -> BizException.param("价格规则不存在"));
        if (rule.status() != 1) {
            throw new BizException(ErrorCode.STOCK_OUT);
        }
        if (rule.channelType() == TradeTypes.CHANNEL_UNION) {
            throw BizException.param("工会渠道请通过工会团购下单");
        }
        LocalDateTime now = Yq.now();
        // 生效区间：PriceRuleBrief（SPI 契约）不带起止时间，直接读本模块的 t_price_rule
        PriceRuleEntity ruleRow = ruleMapper.selectById(rule.id());
        if (ruleRow != null && ((ruleRow.getStartTime() != null && now.isBefore(ruleRow.getStartTime()))
                || (ruleRow.getEndTime() != null && now.isAfter(ruleRow.getEndTime())))) {
            throw BizException.param("该价格未在生效期内");
        }
        // 3 一证 N 张预检（以当前登录用户已实名的证件判断；未实名用户由实名环节兜底）
        if (quotaUsed(openid) + qty > paramService.getInt("card.per_id_limit")) {
            throw new BizException(ErrorCode.REALNAME_LIMIT);
        }
        if (rule.channelType() == TradeTypes.CHANNEL_STUDENT && hasStudentCard(openid)) {
            throw BizException.param("同一证件限 1 张学生卡");
        }
        // 4 库存原子扣减（影响行数 0 → 5002）
        stockService.deduct(rule.id(), qty);
        // 5 建单 + 扩展
        BigDecimal amount = rule.price().multiply(BigDecimal.valueOf(qty));
        OrderEntity order = orderService.create(userId, TradeTypes.BIZ_BUY, amount, amount);
        long productId = product.id();
        long ruleId = rule.id();
        int channelType = rule.channelType();
        String invoiceTitle = trimToNull(req.invoiceTitle());
        String invoiceTaxNo = trimToNull(req.invoiceTaxNo());
        insertExt(order, ext -> {
            ext.setBizType(TradeTypes.BIZ_BUY);
            ext.setProductId(productId);
            ext.setPriceRuleId(ruleId);
            ext.setChannelType(channelType);
            ext.setCardQty(qty);
            ext.setNoRefundConfirmed(1);
            ext.setInvoiceType(invoiceType);
            ext.setInvoiceTitle(invoiceTitle);
            ext.setInvoiceTaxNo(invoiceTaxNo);
        });
        requestIds.put(req.requestId(), order.getOrderNo());
        return new CreatedOrderVo(order.getOrderNo(), order.getPayAmount(), null);
    }

    /** 该 openid 已实名的证件名下占名额（有效 / 冻结 / 审核中）的卡数（只读 t_card / t_card_holder）。 */
    private int quotaUsed(String openid) {
        Integer used = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                        + "WHERE h.openid = ? AND c.status IN (1, 3, 5)", Integer.class, openid);
        return used == null ? 0 : used;
    }

    private boolean hasStudentCard(String openid) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                        + "WHERE h.openid = ? AND c.channel_type = 3 AND c.status IN (1, 3, 5)", Integer.class, openid);
        return n != null && n > 0;
    }

    // ---------- #6 我的订单 ----------

    public PageResult<OrderListVo> list(long userId, String status, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        String where = " AND " + statusFilter(status == null ? "" : status);
        Long total = namedJdbc.queryForObject("SELECT COUNT(*)" + TABLES + where, params, Long.class);
        if (total == null || total == 0) {
            return PageResult.empty(query.pageNo(), query.pageSize());
        }
        List<OrderRow> rows = namedJdbc.query(SELECT_BASE + where + " ORDER BY o.create_time DESC, o.id DESC "
                        + "LIMIT :limit OFFSET :offset", params.addValue("limit", query.pageSize()).addValue("offset", query.offset()),
                this::mapRow);
        Map<Long, String> productNames = new HashMap<>();
        List<OrderListVo> list = new ArrayList<>(rows.size());
        for (OrderRow row : rows) {
            OrderView view = view(row, productNames);
            list.add(new OrderListVo(row.orderNo, row.createTime, row.payTime, row.bizType, TradeTypes.bizName(row.bizType),
                    view.productName, row.cardQty, row.payAmount, row.status, view.cardStatus, view.cardStatusName,
                    view.statusName, view.deadline, view.actions, view.cards));
        }
        return new PageResult<>(list, total, query.pageNo(), query.pageSize());
    }

    private static String statusFilter(String status) {
        return switch (status) {
            case STATUS_PENDING_REALNAME -> "(" + PRIMARY_CARD_STATUS + ") = 0";
            case STATUS_PENDING -> "(" + PRIMARY_CARD_STATUS + ") = 5 OR x.refund_status IN (1, 2, 3)";
            case STATUS_REFUNDED -> "x.refund_status IN (4, 5) OR o.status = 3";
            default -> "1 = 1";
        };
    }

    // ---------- #7 订单详情 ----------

    public OrderDetailVo detail(long userId, String orderNo) {
        OrderRow row = requireOwnedRow(userId, orderNo);
        OrderView view = view(row, new HashMap<>());
        RefundVo refund = row.refundStatus == TradeTypes.REFUND_STATUS_NONE ? null
                : new RefundVo(row.refundType, refundTypeName(row.refundType), row.refundStatus,
                        TradeTypes.refundStatusName(row.refundStatus), row.refundAmount, row.refundReason,
                        row.refundApplyTime, row.refundFinishTime);
        return new OrderDetailVo(row.orderNo, row.createTime, row.payTime, row.status, orderStatusName(row.status),
                row.bizType, TradeTypes.bizName(row.bizType), view.productName, row.cardQty, row.payAmount,
                view.cardStatus, view.cardStatusName, view.statusName, view.cards,
                refund, new InvoiceVo(row.invoiceType, row.invoiceTitle, row.invoiceTaxNo), view.deadline, view.actions);
    }

    /** 本人订单行；不存在 1001，非本人 2002。非卡业务订单（无 ext）只有订单字段。 */
    private OrderRow requireOwnedRow(long userId, String orderNo) {
        OrderEntity order = orderService.findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
        if (order.getUserId() == null || order.getUserId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        List<OrderRow> rows = namedJdbc.query(SELECT_BASE + " AND o.id = :orderId",
                new MapSqlParameterSource("userId", userId).addValue("orderId", order.getId()), this::mapRow);
        if (!rows.isEmpty()) {
            return rows.get(0);
        }
        OrderRow row = new OrderRow();
        row.id = order.getId();
        row.orderNo = order.getOrderNo();
        row.createTime = order.getCreateTime();
        row.payTime = order.getPayTime();
        row.status = order.getStatus() == null ? 0 : order.getStatus();
        row.payAmount = order.getPayAmount();
        row.bizType = order.getBizType() == null ? 0 : order.getBizType();
        row.cardQty = 0;
        row.refundStatus = TradeTypes.REFUND_STATUS_NONE;
        return row;
    }

    // ---------- #9 补差价下单 ----------

    @Transactional
    public CreatedOrderVo diffPay(long userId, String orderNo, String requestId) {
        if (isBlank(requestId)) {
            throw BizException.param("requestId 必填");
        }
        String repeated = requestIds.get(requestId);
        if (repeated != null) {
            return ofOrder(repeated, null);
        }
        OrderEntity order = orderService.findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
        if (order.getUserId() == null || order.getUserId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        OrderExtEntity source = requireExt(order.getId());
        if (source.getBizType() == null || source.getBizType() != TradeTypes.BIZ_BUY
                || order.getStatus() != OrderService.STATUS_PAID) {
            throw BizException.param("订单状态不支持补差价");
        }
        CardBrief card = primaryCard(cardSpi.listByOrder(order.getId()));
        if (card == null || card.status() != CardStatus.VERIFYING || card.holderVerifyStatus() == null
                || card.holderVerifyStatus() != CardStatus.VERIFY_REJECTED) {
            throw BizException.param("订单状态不支持补差价");
        }
        if (refundInProgress(source.getRefundStatus())) {
            throw BizException.param("退款处理中");
        }
        // 幂等：已有待支付的补差价订单 → 直接返回它
        OrderExtEntity existing = extMapper.selectOne(new LambdaQueryWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getSourceOrderId, order.getId())
                .eq(OrderExtEntity::getBizType, TradeTypes.BIZ_DIFF_PAY)
                .orderByDesc(OrderExtEntity::getId)
                .last("LIMIT 1"));
        if (existing != null) {
            OrderEntity pending = orderService.findByNo(existing.getOrderNo()).orElse(null);
            if (pending != null && pending.getStatus() == OrderService.STATUS_UNPAID) {
                requestIds.put(requestId, pending.getOrderNo());
                return new CreatedOrderVo(pending.getOrderNo(), pending.getPayAmount(), null);
            }
        }
        // 差价 = 市民价 − 学生价（学生价取原订单规则价，取不到时用实付 ÷ 卡数）；不扣库存
        BigDecimal studentPrice = productSpi.getPriceRule(source.getPriceRuleId() == null ? 0 : source.getPriceRuleId())
                .map(PriceRuleBrief::price)
                .orElseGet(() -> order.getPayAmount().divide(BigDecimal.valueOf(Math.max(1, nz(source.getCardQty())))));
        BigDecimal diff = citizenPrice(source.getProductId()).subtract(studentPrice);
        if (diff.signum() <= 0) {
            throw BizException.param("无需补差价");
        }
        OrderEntity created = orderService.create(userId, TradeTypes.BIZ_DIFF_PAY, diff, diff);
        long cardId = card.id();
        long productId = source.getProductId();
        long sourceOrderId = order.getId();
        insertExt(created, ext -> {
            ext.setBizType(TradeTypes.BIZ_DIFF_PAY);
            ext.setProductId(productId);
            ext.setChannelType(TradeTypes.CHANNEL_CITIZEN);
            ext.setCardQty(1);
            ext.setCardId(cardId);
            ext.setSourceOrderId(sourceOrderId);
            ext.setNoRefundConfirmed(1);
        });
        requestIds.put(requestId, created.getOrderNo());
        return new CreatedOrderVo(created.getOrderNo(), created.getPayAmount(), null);
    }

    // ---------- #16 续费下单 ----------

    /** 续费价 = 市民价；仅「有效 / 已过期」且已实名的本人卡可续费，入口到期前 renew.before_days 天开放。 */
    @Transactional
    public CreatedOrderVo renew(long userId, String openid, long cardId, String requestId) {
        if (isBlank(requestId)) {
            throw BizException.param("requestId 必填");
        }
        String repeated = requestIds.get(requestId);
        if (repeated != null) {
            return ofOrder(repeated, null);
        }
        CardBrief card = cardSpi.findById(cardId).orElseThrow(() -> new BizException(ErrorCode.CARD_NOT_FOUND));
        // 归属：已实名的卡以实名行 openid 为准（CardBrief 不带 openid，只读核对 t_card_holder）
        String holderOpenid = card.holderId() == null ? null : jdbc.queryForObject(
                "SELECT openid FROM t_card_holder WHERE id = ?", String.class, card.holderId());
        if (holderOpenid == null || openid == null || !holderOpenid.equals(openid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        if (card.status() != CardStatus.ACTIVE && card.status() != CardStatus.EXPIRED) {
            throw BizException.param("该卡不可续费");
        }
        LocalDate today = Yq.today();
        boolean expired = card.status() == CardStatus.EXPIRED || (card.expireDate() != null && card.expireDate().isBefore(today));
        if (!expired && (card.expireDate() == null
                || ChronoUnit.DAYS.between(today, card.expireDate()) > paramService.getInt("renew.before_days"))) {
            throw BizException.param("未到续费时间");
        }
        BigDecimal price = citizenPrice(card.productId());
        OrderEntity created = orderService.create(userId, TradeTypes.BIZ_RENEW, price, price);
        long productId = card.productId();
        insertExt(created, ext -> {
            ext.setBizType(TradeTypes.BIZ_RENEW);
            ext.setProductId(productId);
            ext.setChannelType(TradeTypes.CHANNEL_CITIZEN);
            ext.setCardQty(1);
            ext.setCardId(cardId);
            ext.setNoRefundConfirmed(1);
        });
        requestIds.put(requestId, created.getOrderNo());
        // 预览按今天估算（文档 5.7）
        LocalDate preview = expired || card.expireDate() == null ? Yq.expireDateOf(today)
                : card.expireDate().plusDays(Yq.VALID_DAYS);
        return new CreatedOrderVo(created.getOrderNo(), created.getPayAmount(), preview);
    }

    // ---------- 内部 ----------

    private static boolean refundInProgress(Integer refundStatus) {
        return refundStatus != null && refundStatus >= TradeTypes.REFUND_STATUS_ACCEPTING
                && refundStatus <= TradeTypes.REFUND_STATUS_WAIT_PAY;
    }

    /** 启用规则里的市民价（minQty ≤ 1 的第一条）；没有 → 1001。 */
    private BigDecimal citizenPrice(long productId) {
        return productSpi.listPriceRules(productId, TradeTypes.CHANNEL_CITIZEN).stream()
                .filter(r -> r.minQty() <= 1 && r.status() == 1)
                .map(PriceRuleBrief::price).findFirst()
                .orElseThrow(() -> BizException.param("暂无市民价格"));
    }

    private OrderExtEntity requireExt(long orderId) {
        OrderExtEntity ext = extMapper.selectOne(new LambdaQueryWrapper<OrderExtEntity>().eq(OrderExtEntity::getOrderId, orderId));
        if (ext == null) {
            throw BizException.param("订单状态不支持补差价");
        }
        return ext;
    }

    private void insertExt(OrderEntity order, Consumer<OrderExtEntity> filler) {
        OrderExtEntity ext = new OrderExtEntity();
        ext.setOrderId(order.getId());
        ext.setOrderNo(order.getOrderNo());
        ext.setInvoiceType(1);
        ext.setChannelType(TradeTypes.CHANNEL_CITIZEN);
        ext.setCardQty(1);
        ext.setNoRefundConfirmed(0);
        ext.setRefundType(TradeTypes.REFUND_NONE);
        ext.setRefundStatus(TradeTypes.REFUND_STATUS_NONE);
        filler.accept(ext);
        extMapper.insert(ext);
    }

    private CreatedOrderVo ofOrder(String orderNo, LocalDate preview) {
        OrderEntity order = orderService.requireByNo(orderNo);
        return new CreatedOrderVo(orderNo, order.getPayAmount(), preview);
    }

    /** 主卡：本订单下未作废的第一张（补发后旧卡作废，取新卡）。 */
    private static CardBrief primaryCard(List<CardBrief> cards) {
        if (cards.isEmpty()) {
            return null;
        }
        return cards.stream().filter(c -> c.status() != CardStatus.VOID).findFirst()
                .orElse(cards.get(0));
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String trimToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    public static String orderStatusName(int status) {
        return switch (status) {
            case OrderService.STATUS_UNPAID -> "待支付";
            case OrderService.STATUS_PAID -> "已支付";
            case OrderService.STATUS_CLOSED -> "已关闭";
            case OrderService.STATUS_REFUNDED -> "已退款";
            default -> "未知";
        };
    }

    public static String refundTypeName(Integer type) {
        if (type == null) {
            return "无";
        }
        return switch (type) {
            case TradeTypes.REFUND_SYSTEM_UNREALNAME -> "系统自动·未实名超期";
            case TradeTypes.REFUND_SYSTEM_STUDENT_TIMEOUT -> "系统自动·学生证驳回后 7 天未选";
            case TradeTypes.REFUND_USER_STUDENT -> "用户选择·学生证驳回后选退款";
            case TradeTypes.REFUND_SERVICE -> "客服受理的例外";
            default -> "无";
        };
    }

    /** 订单的展示信息（列表与详情共用）。 */
    private record OrderView(String productName, Integer cardStatus, String cardStatusName, String statusName,
                             String deadline, List<ActionVo> actions, List<OrderCardVo> cards) {
    }

    private OrderView view(OrderRow row, Map<Long, String> productNames) {
        String productName = row.productId == 0 ? null : productNames.computeIfAbsent(row.productId,
                pid -> productSpi.getProduct(pid).map(ProductBrief::productName).orElse(null));
        List<CardBrief> cards = new ArrayList<>();
        if (row.bizType == TradeTypes.BIZ_BUY) {
            cards.addAll(cardSpi.listByOrder(row.id));
        } else if (row.cardId != null) {
            cardSpi.findById(row.cardId).ifPresent(cards::add);
        }
        CardBrief card = primaryCard(cards);
        Integer verifyStatus = card == null ? null : card.holderVerifyStatus();
        String cardStatusName = card == null ? null : CardStatus.statusName(card.status(), verifyStatus);
        String statusName;
        if (row.status == OrderService.STATUS_UNPAID) {
            statusName = "待支付";
        } else if (row.status == OrderService.STATUS_CLOSED) {
            statusName = "已关闭";
        } else if (row.status == OrderService.STATUS_REFUNDED) {
            statusName = "已退款";
        } else if (refundInProgress(row.refundStatus)) {
            statusName = TradeTypes.refundStatusName(row.refundStatus);
        } else if (card == null) {
            statusName = "开卡处理中";
        } else {
            statusName = cardStatusName;
        }
        String deadline = null;
        BigDecimal diff = null;
        if (card != null) {
            if (card.status() == CardStatus.PENDING_REALNAME && card.realnameDeadline() != null) {
                deadline = card.realnameDeadline() + " 23:59:59";
            } else if (card.status() == CardStatus.VERIFYING && verifyStatus != null
                    && verifyStatus == CardStatus.VERIFY_REJECTED) {
                LocalDateTime verifyTime = card.holderId() == null ? null : jdbc.queryForObject(
                        "SELECT verify_time FROM t_card_holder WHERE id = ?", LocalDateTime.class, card.holderId());
                if (verifyTime != null) {
                    // 7 天截止时间不落库，按实名行 verify_time 推导
                    deadline = verifyTime.plusDays(paramService.getInt("student.decide_days")).format(DATE_TIME);
                }
                diff = diffAmount(row);
            }
        }
        List<OrderCardVo> cardVos = cards.stream().map(c -> new OrderCardVo(c.id(), c.cardNo(), c.status(),
                CardStatus.statusName(c.status(), c.holderVerifyStatus()), c.startDate(), c.expireDate())).toList();
        return new OrderView(productName, card == null ? null : card.status(), cardStatusName, statusName, deadline,
                actions(row, card, diff), cardVos);
    }

    /** 补差价 = 市民价 − 学生价（学生价取原订单规则价，取不到时用实付 ÷ 卡数）。 */
    private BigDecimal diffAmount(OrderRow row) {
        BigDecimal studentPrice = row.priceRuleId == null ? null
                : productSpi.getPriceRule(row.priceRuleId).map(PriceRuleBrief::price).orElse(null);
        if (studentPrice == null) {
            studentPrice = row.payAmount.divide(BigDecimal.valueOf(Math.max(1, row.cardQty)));
        }
        return citizenPrice(row.productId).subtract(studentPrice);
    }

    /** actions（文档 U14 表格）：前端按数组渲染，不做判断。 */
    private List<ActionVo> actions(OrderRow row, CardBrief card, BigDecimal diff) {
        if (row.status == OrderService.STATUS_UNPAID) {
            return List.of(new ActionVo("pay", "去支付"));
        }
        if (row.status == OrderService.STATUS_CLOSED || row.status == OrderService.STATUS_REFUNDED) {
            return List.of();
        }
        if (row.bizType != TradeTypes.BIZ_BUY) {
            return List.of(new ActionVo("view_card", "查看卡"));
        }
        if (row.refundStatus >= TradeTypes.REFUND_STATUS_ACCEPTING) {
            return List.of(); // 退款进行中展示进度；已驳回展示原因
        }
        if (card == null) {
            return List.of();
        }
        return switch (card.status()) {
            case CardStatus.PENDING_REALNAME -> List.of(new ActionVo("realname", "去实名"),
                    new ActionVo("refund", "联系客服退款"));
            case CardStatus.VERIFYING -> verifyStatusRejected(card)
                    ? List.of(new ActionVo("diff_pay", "补差价 ¥" + (diff == null ? "0.00" : diff.toPlainString())),
                            new ActionVo("refund", "全额退款"))
                    : List.of();
            case CardStatus.ACTIVE, CardStatus.EXPIRED -> List.of(new ActionVo("view_card", "查看卡"),
                    new ActionVo("renew", "续费"));
            default -> List.of();
        };
    }

    private static boolean verifyStatusRejected(CardBrief card) {
        return card.holderVerifyStatus() != null && card.holderVerifyStatus() == CardStatus.VERIFY_REJECTED;
    }

    private OrderRow mapRow(ResultSet rs, int n) throws SQLException {
        OrderRow row = new OrderRow();
        row.id = rs.getLong("id");
        row.orderNo = rs.getString("order_no");
        row.createTime = time(rs, "create_time");
        row.payTime = time(rs, "pay_time");
        row.status = rs.getInt("status");
        row.payAmount = rs.getBigDecimal("pay_amount");
        row.bizType = rs.getInt("biz_type");
        row.productId = rs.getLong("product_id");
        row.priceRuleId = rs.getObject("price_rule_id") == null ? null : rs.getLong("price_rule_id");
        row.channelType = rs.getInt("channel_type");
        row.cardQty = rs.getInt("card_qty");
        row.cardId = rs.getObject("card_id") == null ? null : rs.getLong("card_id");
        row.refundType = rs.getObject("refund_type") == null ? null : rs.getInt("refund_type");
        row.refundStatus = rs.getInt("refund_status");
        row.refundAmount = rs.getBigDecimal("refund_amount");
        row.refundReason = rs.getString("refund_reason");
        row.refundApplyTime = time(rs, "refund_apply_time");
        row.refundFinishTime = time(rs, "refund_finish_time");
        row.invoiceType = rs.getInt("invoice_type");
        row.invoiceTitle = rs.getString("invoice_title");
        row.invoiceTaxNo = rs.getString("invoice_tax_no");
        row.cardStatus = rs.getObject("card_status") == null ? null : rs.getInt("card_status");
        return row;
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toLocalDateTime();
    }

    /** 查询结果行（订单 + 扩展 + 主卡状态）。 */
    static final class OrderRow {
        long id;
        String orderNo;
        LocalDateTime createTime;
        LocalDateTime payTime;
        int status;
        BigDecimal payAmount;
        int bizType;
        long productId;
        Long priceRuleId;
        int channelType;
        int cardQty;
        Long cardId;
        Integer refundType;
        int refundStatus;
        BigDecimal refundAmount;
        String refundReason;
        LocalDateTime refundApplyTime;
        LocalDateTime refundFinishTime;
        int invoiceType;
        String invoiceTitle;
        String invoiceTaxNo;
        Integer cardStatus;
    }
}
