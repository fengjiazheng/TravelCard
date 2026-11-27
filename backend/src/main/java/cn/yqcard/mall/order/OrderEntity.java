package cn.yqcard.mall.order;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * [替身] 现有订单主表 t_order（文档约定不改结构，卡业务字段放 t_order_ext）。
 *
 * <p>状态：0 待支付 1 已支付 2 已关闭（超时 / 取消）3 已全额退款。
 */
@Data
@TableName("t_order")
public class OrderEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long userId;
    /** 1 购卡 2 续费 3 补差价 */
    private Integer bizType;
    private BigDecimal totalAmount;
    private BigDecimal payAmount;
    private Integer status;
    /** wechat / mock */
    private String payChannel;
    private String transactionId;
    private LocalDateTime payTime;
    private LocalDateTime closeTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
