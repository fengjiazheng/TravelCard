package cn.yqcard.mall.order;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * [替身] 订单主表的最小能力：创建、查询、标记支付 / 关闭 / 退款。
 *
 * <p>卡业务下单（接口 #4 / #9 / #16）由 trade 模块实现：在同一个事务里调用 {@link #create}
 * 并写入 t_order_ext、扣减库存。支付回调（{@link cn.yqcard.mall.pay.PayController}）只做
 * {@link #markPaid} 并发布 {@link cn.yqcard.mall.pay.OrderPaidEvent}，不改支付链路语义。
 */
@Service
public class OrderService {
    public static final int STATUS_UNPAID = 0;
    public static final int STATUS_PAID = 1;
    public static final int STATUS_CLOSED = 2;
    public static final int STATUS_REFUNDED = 3;
    /** t_order.pay_channel：支付替身（回调 / 开发支付）。接入微信支付后真支付记 wechat。 */
    public static final String PAY_CHANNEL_MOCK = "mock";
    /** t_order.pay_channel：后台登记的线下收款（对公转账）。 */
    public static final String PAY_CHANNEL_OFFLINE = "offline";

    private final OrderMapper mapper;

    public OrderService(OrderMapper mapper) {
        this.mapper = mapper;
    }

    /** 创建待支付订单，单号 DD + yyyyMMdd + 5 位序号。 */
    @Transactional
    public OrderEntity create(long userId, int bizType, BigDecimal totalAmount, BigDecimal payAmount) {
        OrderEntity order = new OrderEntity();
        order.setUserId(userId);
        order.setBizType(bizType);
        order.setTotalAmount(totalAmount);
        order.setPayAmount(payAmount);
        order.setStatus(STATUS_UNPAID);
        for (int attempt = 0; attempt < 3; attempt++) {
            order.setOrderNo(Yq.OrderNos.next("DD"));
            try {
                mapper.insert(order);
                return order;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                if (attempt == 2) {
                    throw e;
                }
            }
        }
        throw new IllegalStateException("unreachable");
    }

    public Optional<OrderEntity> findByNo(String orderNo) {
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)));
    }

    public OrderEntity requireByNo(String orderNo) {
        return findByNo(orderNo).orElseThrow(() -> BizException.param("订单不存在"));
    }

    /**
     * 支付成功：待支付 → 已支付。重复回调返回 false（幂等）。
     * 已关闭订单收到支付成功是异常情况，抛 1001，由调用方记录并人工处理。
     * 支付方式记 mock（支付替身的回调 / 开发支付）；后台登记的线下收款走带 payChannel 的重载。
     */
    @Transactional
    public boolean markPaid(String orderNo, String transactionId, LocalDateTime payTime) {
        return markPaid(orderNo, transactionId, payTime, PAY_CHANNEL_MOCK);
    }

    /**
     * 同上，并记录支付方式：{@value #PAY_CHANNEL_MOCK} 或 {@value #PAY_CHANNEL_OFFLINE}（线下收款）。
     * 后台订单列表按它区分「微信支付」和「对公转账」，不能一律记成 mock。
     */
    @Transactional
    public boolean markPaid(String orderNo, String transactionId, LocalDateTime payTime, String payChannel) {
        OrderEntity order = requireByNo(orderNo);
        if (order.getStatus() == STATUS_PAID) {
            return false;
        }
        if (order.getStatus() != STATUS_UNPAID) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED,
                    "订单状态为 " + order.getStatus() + "，不能标记支付");
        }
        order.setStatus(STATUS_PAID);
        order.setPayChannel(payChannel == null || payChannel.isBlank() ? PAY_CHANNEL_MOCK : payChannel);
        order.setTransactionId(transactionId);
        order.setPayTime(payTime == null ? LocalDateTime.now() : payTime);
        mapper.updateById(order);
        return true;
    }

    @Transactional
    public void markClosed(String orderNo) {
        OrderEntity order = requireByNo(orderNo);
        if (order.getStatus() == STATUS_UNPAID) {
            order.setStatus(STATUS_CLOSED);
            order.setCloseTime(LocalDateTime.now());
            mapper.updateById(order);
        }
    }

    /** 全额退款完成：已支付 → 已退款。 */
    @Transactional
    public void markRefunded(String orderNo) {
        OrderEntity order = requireByNo(orderNo);
        if (order.getStatus() == STATUS_PAID) {
            order.setStatus(STATUS_REFUNDED);
            mapper.updateById(order);
        }
    }
}
