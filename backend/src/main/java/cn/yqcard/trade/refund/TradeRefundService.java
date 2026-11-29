package cn.yqcard.trade.refund;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.mall.order.OrderService;
import cn.yqcard.mall.pay.WechatPayClient;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.order.OrderExtEntity;
import cn.yqcard.trade.order.OrderExtMapper;
import cn.yqcard.trade.order.TradeOrderService;
import cn.yqcard.trade.product.PriceRuleStockMapper;
import cn.yqcard.trade.refund.vo.TradeRefundVos.AdminRefundVo;
import cn.yqcard.trade.refund.vo.TradeRefundVos.ApplyRefundVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 退款（文档 5.8）：申请 #8 → 受理 #61 → 财务审核发起退款 #62 / 驳回 #63；系统自动退款（TradeSpi）；重试任务；后台列表 #60。
 *
 * <p>所有退款字段都在 t_order_ext，只用 LambdaUpdateWrapper set 退款相关列。
 * 微信退款调用放在事务之外：事务 1 置「待打款」+ 写 out_refund_no → 调退款 → 事务 2 置「已退款」、订单退款、卡置退款、库存回补、通知；
 * 失败保持 3 并告警，由重试任务用同一个 out_refund_no 再调（幂等）。
 */
@Service
public class TradeRefundService {
    static final String REASON_UNREALNAME = "个人卡超 90 天未实名，系统自动退款";
    static final String REASON_STUDENT_TIMEOUT = "学生证驳回后 7 天未选择，系统自动退款";
    /** 待打款重试的宽限期：只处理 update_time 早于 5 分钟前的记录。 */
    static final int RETRY_GRACE_MINUTES = 5;
    private static final Logger log = LoggerFactory.getLogger(TradeRefundService.class);

    private final OrderService orderService;
    private final OrderExtMapper extMapper;
    private final PriceRuleStockMapper stockMapper;
    private final CardSpi cardSpi;
    private final WechatPayClient wechatPayClient;
    private final AuditLogService auditLog;
    private final NotifyService notifyService;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public TradeRefundService(OrderService orderService, OrderExtMapper extMapper, PriceRuleStockMapper stockMapper,
                              CardSpi cardSpi, WechatPayClient wechatPayClient, AuditLogService auditLog,
                              NotifyService notifyService, JdbcTemplate jdbc, PlatformTransactionManager txManager) {
        this.orderService = orderService;
        this.extMapper = extMapper;
        this.stockMapper = stockMapper;
        this.cardSpi = cardSpi;
        this.wechatPayClient = wechatPayClient;
        this.auditLog = auditLog;
        this.notifyService = notifyService;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
    }

    // ---------- #8 用户申请退款 ----------

    @Transactional
    public ApplyRefundVo apply(long userId, String orderNo, String reason) {
        if (reason == null || reason.trim().length() < 5 || reason.trim().length() > 200) {
            throw BizException.param("申请原因须为 5~200 字");
        }
        OrderEntity order = orderService.findByNo(orderNo).orElse(null);
        if (order == null || order.getUserId() == null || order.getUserId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        OrderExtEntity ext = extOf(order.getId());
        if (ext == null || order.getStatus() == null || order.getStatus() != OrderService.STATUS_PAID) {
            throw new BizException(ErrorCode.REFUND_NOT_ALLOWED);
        }
        int rs = nz(ext.getRefundStatus());
        if (rs >= TradeTypes.REFUND_STATUS_ACCEPTING && rs <= TradeTypes.REFUND_STATUS_WAIT_PAY) {
            throw new BizException(ErrorCode.REFUND_PROCESSING);
        }
        if (rs == TradeTypes.REFUND_STATUS_DONE) {
            throw new BizException(ErrorCode.REFUND_NOT_ALLOWED);
        }
        // 资格：购卡订单全部卡待实名（客服受理的例外）或 有卡审核中且学生证已驳回（用户选择）；已驳回（5）允许重新申请
        int refundType;
        if (ext.getBizType() == TradeTypes.BIZ_BUY) {
            List<CardBrief> cards = cardSpi.listByOrder(order.getId());
            boolean allPending = !cards.isEmpty() && cards.stream()
                    .allMatch(c -> c.status() == CardStatus.PENDING_REALNAME);
            boolean studentRejected = cards.stream().anyMatch(c -> c.status() == CardStatus.VERIFYING
                    && c.holderVerifyStatus() != null && c.holderVerifyStatus() == CardStatus.VERIFY_REJECTED);
            if (studentRejected) {
                refundType = TradeTypes.REFUND_USER_STUDENT;
            } else if (allPending) {
                refundType = TradeTypes.REFUND_SERVICE;
            } else {
                throw new BizException(ErrorCode.REFUND_NOT_ALLOWED, "卡开出后不支持退款");
            }
        } else {
            throw new BizException(ErrorCode.REFUND_NOT_ALLOWED, "卡开出后不支持退款");
        }
        LocalDateTime now = Yq.now();
        LambdaUpdateWrapper<OrderExtEntity> update = new LambdaUpdateWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getId, ext.getId())
                .set(OrderExtEntity::getRefundType, refundType)
                .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_ACCEPTING)
                .set(OrderExtEntity::getRefundReason, reason.trim())
                .set(OrderExtEntity::getRefundApplyTime, now)
                .set(OrderExtEntity::getRefundAuditTime, null)
                .set(OrderExtEntity::getRefundFinishTime, null)
                .set(OrderExtEntity::getRefundOutNo, null);
        if (refundType == TradeTypes.REFUND_USER_STUDENT) {
            update.set(OrderExtEntity::getRefundAmount, order.getPayAmount());
        }
        extMapper.update(null, update);
        auditLog.logSystem("refund_apply", "order", order.getId(), "用户申请退款：type=" + refundType);
        String openid = openidOf(order.getUserId());
        if (openid != null) {
            notifyService.subscribe("refund_accepted", openid, "退款进度通知",
                    NotifyService.params("orderNo", order.getOrderNo(), "status", "已受理"), "order", order.getOrderNo());
        }
        return new ApplyRefundVo(refundType, TradeOrderService.refundTypeName(refundType), TradeTypes.REFUND_STATUS_ACCEPTING,
                TradeTypes.refundStatusName(TradeTypes.REFUND_STATUS_ACCEPTING));
    }

    // ---------- #61 客服受理 ----------

    @Transactional
    public int accept(long extId, String remark, BigDecimal refundAmount) {
        if (remark == null || remark.isBlank()) {
            throw BizException.param("受理意见必填");
        }
        OrderExtEntity ext = requireExt(extId);
        OrderEntity order = requireOrder(ext);
        if (nz(ext.getRefundStatus()) != TradeTypes.REFUND_STATUS_ACCEPTING) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "仅「客服受理中」的退款可以受理");
        }
        BigDecimal amount = ext.getRefundAmount() == null ? order.getPayAmount() : ext.getRefundAmount();
        if (refundAmount != null) {
            if (refundAmount.signum() <= 0 || refundAmount.compareTo(order.getPayAmount()) > 0) {
                throw BizException.param("退款金额须大于 0 且不超过实付金额");
            }
            amount = refundAmount;
        }
        Map<String, Object> before = audit("refundStatus", nz(ext.getRefundStatus()), "refundAmount", ext.getRefundAmount());
        extMapper.update(null, new LambdaUpdateWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getId, extId)
                .eq(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_ACCEPTING)
                .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_FINANCE)
                .set(OrderExtEntity::getRefundAmount, amount.setScale(2, java.math.RoundingMode.HALF_UP)));
        auditLog.log("refund_accept", "order", order.getId(), before,
                audit("refundStatus", TradeTypes.REFUND_STATUS_WAIT_FINANCE, "refundAmount", amount),
                "受理通过：" + remark.trim());
        return TradeTypes.REFUND_STATUS_WAIT_FINANCE;
    }

    // ---------- #62 财务审核（发起退款） ----------

    /** 事务 1 置待打款 → 事务外调微信退款 → 事务 2 置已退款。失败保持 3 并告警，返回 5003。 */
    public int approve(long extId) {
        OrderExtEntity ext = requireExt(extId);
        OrderEntity order = requireOrder(ext);
        if (nz(ext.getRefundStatus()) != TradeTypes.REFUND_STATUS_WAIT_FINANCE) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "仅「待财务审核」的退款可以审核");
        }
        BigDecimal amount = ext.getRefundAmount() == null ? order.getPayAmount() : ext.getRefundAmount();
        String outNo = tx.execute(status -> {
            String no = nextOutNo(ext.getRefundOutNo(), order.getOrderNo());
            int rows = extMapper.update(null, new LambdaUpdateWrapper<OrderExtEntity>()
                    .eq(OrderExtEntity::getId, extId)
                    .eq(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_FINANCE)
                    .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_PAY)
                    .set(OrderExtEntity::getRefundAuditTime, Yq.now())
                    .set(OrderExtEntity::getRefundOutNo, no));
            if (rows == 0) {
                throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "退款状态已变更，请刷新后重试");
            }
            return no;
        });
        try {
            wechatPayClient.refund(outNo, order.getTransactionId(), amount, ext.getRefundReason());
        } catch (RuntimeException e) {
            log.error("微信退款调用失败 orderNo={} out={} {}", order.getOrderNo(), outNo, e.toString());
            notifyService.alert("refund_failed", "orderNo=" + order.getOrderNo() + " out=" + outNo);
            throw new BizException(ErrorCode.PAY_FAILED);
        }
        Map<String, Object> before = audit("refundStatus", TradeTypes.REFUND_STATUS_WAIT_PAY, "refundAmount", amount);
        Map<String, Object> after = audit("refundStatus", TradeTypes.REFUND_STATUS_DONE, "refundAmount", amount,
                "outRefundNo", outNo);
        tx.executeWithoutResult(status -> {
            finish(ext, order, amount);
            auditLog.log("refund_approve", "order", order.getId(), before, after, "财务审核通过并发起退款");
        });
        return TradeTypes.REFUND_STATUS_DONE;
    }

    // ---------- #63 驳回 ----------

    @Transactional
    public int reject(long extId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw BizException.param("驳回原因必填");
        }
        OrderExtEntity ext = requireExt(extId);
        OrderEntity order = requireOrder(ext);
        int rs = nz(ext.getRefundStatus());
        if (rs != TradeTypes.REFUND_STATUS_ACCEPTING && rs != TradeTypes.REFUND_STATUS_WAIT_FINANCE) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "仅受理中或待财务审核的退款可以驳回");
        }
        Map<String, Object> before = audit("refundStatus", rs);
        extMapper.update(null, new LambdaUpdateWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getId, extId)
                .in(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_ACCEPTING, TradeTypes.REFUND_STATUS_WAIT_FINANCE)
                .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_REJECTED)
                .set(OrderExtEntity::getRefundReason, reason.trim())
                .set(OrderExtEntity::getRefundAuditTime, Yq.now()));
        auditLog.log("refund_reject", "order", order.getId(), before,
                audit("refundStatus", TradeTypes.REFUND_STATUS_REJECTED), "驳回退款：" + reason.trim());
        notifyResult(order, ext, "已驳回", amountOf(ext, order), reason.trim());
        return TradeTypes.REFUND_STATUS_REJECTED;
    }

    // ---------- TradeSpi：系统自动退款 / 库存回补 ----------

    /** 个人卡超 90 天未实名 / 学生证驳回后 7 天未选：直接 3 → 4。幂等、失败不抛（保持 3 + 告警，由重试任务处理）。 */
    public void autoRefund(long cardId, long orderId, int refundType) {
        OrderExtEntity ext = extOf(orderId);
        OrderEntity order = orderService.findByNo(ext == null ? "" : ext.getOrderNo()).orElse(null);
        if (ext == null || order == null) {
            return;
        }
        if (nz(ext.getRefundStatus()) == TradeTypes.REFUND_STATUS_DONE) {
            cardSpi.markRefunded(cardId); // 确保卡已置退款
            return;
        }
        int rs = nz(ext.getRefundStatus());
        if (rs >= TradeTypes.REFUND_STATUS_ACCEPTING && rs <= TradeTypes.REFUND_STATUS_WAIT_PAY) {
            return; // 人工流程进行中 / 待打款由重试任务处理
        }
        if (order.getStatus() == null || order.getStatus() != OrderService.STATUS_PAID) {
            return;
        }
        // 卡状态守卫：未实名退款只针对待实名卡；学生超期退款只针对审核中且已驳回的卡（调用方已过滤，这里兜底）
        if (!cardMatchesRefundType(cardId, refundType)) {
            return;
        }
        BigDecimal amount = order.getPayAmount();
        String reason = refundType == TradeTypes.REFUND_SYSTEM_STUDENT_TIMEOUT ? REASON_STUDENT_TIMEOUT : REASON_UNREALNAME;
        String outNo = tx.execute(status -> {
            String no = nextOutNo(ext.getRefundOutNo(), order.getOrderNo());
            extMapper.update(null, new LambdaUpdateWrapper<OrderExtEntity>()
                    .eq(OrderExtEntity::getId, ext.getId())
                    .set(OrderExtEntity::getRefundType, refundType)
                    .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_PAY)
                    .set(OrderExtEntity::getRefundAmount, amount)
                    .set(OrderExtEntity::getRefundReason, reason)
                    .set(OrderExtEntity::getRefundApplyTime, Yq.now())
                    .set(OrderExtEntity::getRefundOutNo, no));
            return no;
        });
        if (!callRefund(order, outNo, amount, reason)) {
            return;
        }
        tx.executeWithoutResult(status -> {
            finish(ext, order, amount);
            auditLog.logSystem("refund_auto", "order", order.getId(), "type=" + refundType + " out=" + outNo);
        });
    }

    /** 自动退款前的卡状态守卫（不满足时静默返回）。 */
    private boolean cardMatchesRefundType(long cardId, int refundType) {
        CardBrief card = cardSpi.findById(cardId).orElse(null);
        if (card == null) {
            return false;
        }
        int status = card.status();
        Integer holderVerifyStatus = card.holderVerifyStatus();
        if (refundType == TradeTypes.REFUND_SYSTEM_UNREALNAME) {
            return status == CardStatus.PENDING_REALNAME;
        }
        if (refundType == TradeTypes.REFUND_SYSTEM_STUDENT_TIMEOUT) {
            return status == CardStatus.VERIFYING && holderVerifyStatus != null
                    && holderVerifyStatus == CardStatus.VERIFY_REJECTED;
        }
        return false;
    }

    /** 订单关闭（30 分钟未支付）或全额退款后回补价格规则的已售数量（不低于 0）。 */
    public void releaseStock(long priceRuleId, int qty) {
        if (priceRuleId <= 0 || qty <= 0) {
            return;
        }
        stockMapper.release(priceRuleId, qty);
    }

    // ---------- 重试任务（每 5 分钟） ----------

    /** 待打款且 update_time 早于宽限期的退款：用同一个 out_refund_no 再调一次；每条独立事务。返回成功条数。 */
    public int retryPendingRefunds() {
        List<OrderExtEntity> pending = extMapper.selectList(new LambdaQueryWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_PAY)
                .lt(OrderExtEntity::getUpdateTime, Yq.now().minusMinutes(RETRY_GRACE_MINUTES))
                .orderByAsc(OrderExtEntity::getId));
        log.info("退款重试任务开始，待处理 {} 条", pending.size());
        int ok = 0;
        int failed = 0;
        for (OrderExtEntity ext : pending) {
            OrderEntity order = orderService.findByNo(ext.getOrderNo()).orElse(null);
            if (order == null || ext.getRefundOutNo() == null) {
                continue;
            }
            BigDecimal amount = amountOf(ext, order);
            if (callRefund(order, ext.getRefundOutNo(), amount, ext.getRefundReason())) {
                tx.executeWithoutResult(status -> {
                    finish(ext, order, amount);
                    auditLog.logSystem("refund_retry", "order", order.getId(), "out=" + ext.getRefundOutNo());
                });
                ok++;
            } else {
                failed++;
            }
        }
        log.info("退款重试任务结束，成功 {} 条，失败 {} 条", ok, failed);
        return ok;
    }

    // ---------- #60 后台退款列表 ----------

    public PageResult<AdminRefundVo> page(Integer refundStatus, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        Page<OrderExtEntity> page = extMapper.selectPage(query.toPage(), new LambdaQueryWrapper<OrderExtEntity>()
                .gt(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_NONE)
                .eq(refundStatus != null, OrderExtEntity::getRefundStatus, refundStatus)
                .orderByDesc(OrderExtEntity::getRefundApplyTime)
                .orderByDesc(OrderExtEntity::getId));
        List<AdminRefundVo> list = page.getRecords().stream().map(ext -> {
            OrderEntity order = orderService.findByNo(ext.getOrderNo()).orElse(null);
            String holderMask = null;
            List<CardBrief> cards = ext.getBizType() != null && ext.getBizType() == TradeTypes.BIZ_BUY
                    ? cardSpi.listByOrder(ext.getOrderId())
                    : ext.getCardId() == null ? List.of() : cardSpi.findById(ext.getCardId()).map(List::of).orElse(List.of());
            for (CardBrief c : cards) {
                if (c.holderMask() != null) {
                    holderMask = c.holderMask();
                    break;
                }
            }
            return new AdminRefundVo(ext.getId(), ext.getOrderNo(), nz(ext.getBizType()), TradeTypes.bizName(nz(ext.getBizType())),
                    nz(ext.getChannelType()), TradeTypes.channelName(nz(ext.getChannelType())), holderMask,
                    ext.getRefundType(), TradeOrderService.refundTypeName(ext.getRefundType()), nz(ext.getRefundStatus()),
                    TradeTypes.refundStatusName(nz(ext.getRefundStatus())), ext.getRefundAmount(),
                    order == null ? null : order.getPayAmount(), ext.getRefundApplyTime(), ext.getRefundReason(),
                    ext.getRefundAuditTime(), ext.getRefundFinishTime());
        }).toList();
        return new PageResult<>(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    // ---------- 内部 ----------

    /** 退款成功后的落库（事务内）：ext 4、订单已退款、卡置退款、库存回补、通知用户。 */
    private void finish(OrderExtEntity ext, OrderEntity order, BigDecimal amount) {
        extMapper.update(null, new LambdaUpdateWrapper<OrderExtEntity>()
                .eq(OrderExtEntity::getId, ext.getId())
                .in(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_WAIT_PAY, TradeTypes.REFUND_STATUS_DONE)
                .set(OrderExtEntity::getRefundStatus, TradeTypes.REFUND_STATUS_DONE)
                .set(OrderExtEntity::getRefundFinishTime, Yq.now()));
        orderService.markRefunded(order.getOrderNo());
        List<CardBrief> cards = ext.getBizType() != null && ext.getBizType() == TradeTypes.BIZ_BUY
                ? cardSpi.listByOrder(order.getId())
                : ext.getCardId() == null ? List.of() : cardSpi.findById(ext.getCardId()).map(List::of).orElse(List.of());
        cards.forEach(c -> cardSpi.markRefunded(c.id()));
        if (ext.getPriceRuleId() != null) {
            releaseStock(ext.getPriceRuleId(), nz(ext.getCardQty()));
        }
        notifyResult(order, ext, "已退款", amount, null);
    }

    /** 调微信退款（事务外）；失败 → 保持待打款 + 告警，返回 false。 */
    private boolean callRefund(OrderEntity order, String outNo, BigDecimal amount, String reason) {
        try {
            wechatPayClient.refund(outNo, order.getTransactionId(), amount, reason);
            return true;
        } catch (RuntimeException e) {
            log.error("微信退款调用失败 orderNo={} out={} {}", order.getOrderNo(), outNo, e.toString());
            notifyService.alert("refund_failed", "orderNo=" + order.getOrderNo() + " out=" + outNo);
            return false;
        }
    }

    /** out_refund_no = RF + 订单号 + 两位序号：首次 01，已有则递增（≤ 32 字符）。 */
    static String nextOutNo(String previous, String orderNo) {
        int seq = 1;
        if (previous != null && previous.length() >= 2 && previous.startsWith("RF" + orderNo)) {
            try {
                seq = Integer.parseInt(previous.substring(previous.length() - 2)) + 1;
            } catch (NumberFormatException ignored) {
                seq = 1;
            }
        }
        return ("RF" + orderNo + String.format("%02d", seq)).substring(0, Math.min(32, "RF".length() + orderNo.length() + 2));
    }

    /** 退款结果通知：订阅消息 + 短信（有实名手机尾号时）。 */
    private void notifyResult(OrderEntity order, OrderExtEntity ext, String status, BigDecimal amount, String reason) {
        String openid = openidOf(order.getUserId());
        String amountText = amount == null ? "" : amount.toPlainString();
        if (openid != null) {
            notifyService.subscribe("refund_result", openid, "退款进度通知",
                    NotifyService.params("orderNo", order.getOrderNo(), "status", status, "amount", amountText,
                            "reason", reason == null ? "" : reason), "order", order.getOrderNo());
        }
        String mobileTail = mobileTailOf(ext, order);
        if (mobileTail != null) {
            String text = "退款结果：" + status + (amount == null ? "" : "，金额 " + amountText)
                    + (reason == null ? "" : "，原因：" + reason);
            notifyService.sms("refund_result", mobileTail, text, "order", order.getOrderNo());
        }
    }

    private String mobileTailOf(OrderExtEntity ext, OrderEntity order) {
        List<CardBrief> cards = ext.getBizType() != null && ext.getBizType() == TradeTypes.BIZ_BUY
                ? cardSpi.listByOrder(order.getId())
                : ext.getCardId() == null ? List.of() : cardSpi.findById(ext.getCardId()).map(List::of).orElse(List.of());
        for (CardBrief c : cards) {
            if (c.holderId() != null) {
                return jdbc.queryForObject("SELECT mobile_tail FROM t_card_holder WHERE id = ?", String.class, c.holderId());
            }
        }
        return null;
    }

    private String openidOf(Long userId) {
        return userId == null ? null : jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
    }

    private OrderExtEntity extOf(long orderId) {
        return extMapper.selectOne(new LambdaQueryWrapper<OrderExtEntity>().eq(OrderExtEntity::getOrderId, orderId));
    }

    private OrderExtEntity requireExt(long extId) {
        OrderExtEntity ext = extMapper.selectById(extId);
        if (ext == null) {
            throw BizException.param("退款单不存在");
        }
        return ext;
    }

    private OrderEntity requireOrder(OrderExtEntity ext) {
        return orderService.findByNo(ext.getOrderNo()).orElseThrow(() -> BizException.param("订单不存在"));
    }

    private static BigDecimal amountOf(OrderExtEntity ext, OrderEntity order) {
        return ext.getRefundAmount() == null ? order.getPayAmount() : ext.getRefundAmount();
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    /** 审计 before/after 用的 Map（允许 null 值）。 */
    private static Map<String, Object> audit(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
