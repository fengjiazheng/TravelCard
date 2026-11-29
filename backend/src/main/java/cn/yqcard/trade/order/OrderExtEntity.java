package cn.yqcard.trade.order;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单扩展 t_order_ext（文档 6.3.2）：现有订单表不改结构，卡业务字段全部挂在这里。
 *
 * <p>同一行的两类列由两个 Worker 分别写：下单相关列（product_id、price_rule_id、channel_*、card_qty、
 * card_id、source_order_id、no_refund_confirmed、invoice_*）由 trade.order 写；退款相关列（refund_*、
 * student_deadline）由 trade.refund 写。更新时请用 LambdaUpdateWrapper 只 set 自己负责的列，
 * 不要用 updateById 整行覆盖。
 */
@Data
@TableName("t_order_ext")
public class OrderExtEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 现有订单表 t_order.id */
    private Long orderId;
    /** 订单号（冗余，便于查询与幂等） */
    private String orderNo;
    /** 1 购卡 2 续费 3 补差价 */
    private Integer bizType;
    private Long productId;
    /** 命中的价格规则 id */
    private Long priceRuleId;
    /** 1 工会 2 市民 3 学生 */
    private Integer channelType;
    /** 工会单位 id */
    private Long channelId;
    private Integer cardQty;
    /** 续费 / 补差价对应的卡 id */
    private Long cardId;
    /** 补差价对应的原订单 id */
    private Long sourceOrderId;
    /** 是否已勾选「卡开出后不支持退款」1 是 0 否 */
    private Integer noRefundConfirmed;
    /** 0 无 1 系统自动·未实名超期 2 系统自动·学生证驳回后 7 天未选 3 用户选择·学生证驳回后选退款 4 客服受理的例外 */
    private Integer refundType;
    /** 0 无 1 客服受理中 2 待财务审核 3 待打款 4 已退款 5 已驳回 */
    private Integer refundStatus;
    private BigDecimal refundAmount;
    /** 申请原因 / 受理意见 / 驳回原因 */
    private String refundReason;
    private LocalDateTime refundApplyTime;
    private LocalDateTime refundAuditTime;
    private LocalDateTime refundFinishTime;
    /** 微信退款单号 out_refund_no，幂等键 */
    private String refundOutNo;
    /** 学生证驳回后的 7 天处理截止时间 */
    private LocalDateTime studentDeadline;
    /** 发票抬头 1 个人 2 单位 */
    private Integer invoiceType;
    private String invoiceTitle;
    private String invoiceTaxNo;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
