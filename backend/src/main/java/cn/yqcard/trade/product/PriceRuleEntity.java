package cn.yqcard.trade.product;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 价格规则 t_price_rule（文档 6.3.1、5.1.3）。
 *
 * <p>库存：下单时 sold_count 原子自增（带限量条件，影响行数 0 即 5002）；订单关闭 / 全额退款后回补。
 * 两处写入不在同一个 Worker：下单扣减在 trade.order，回补在 trade.refund（TradeSpi.releaseStock）。
 */
@Data
@TableName("t_price_rule")
public class PriceRuleEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long productId;
    /** 1 工会 2 市民 3 学生 */
    private Integer channelType;
    /** 单价（元） */
    private BigDecimal price;
    /** 阶梯起订量 */
    private Integer minQty;
    /** 阶梯上限，0 表示不限 */
    private Integer maxQty;
    /** 限量，0 表示不限；学生卡 3000 */
    private Integer stockLimit;
    /** 已售数量 */
    private Integer soldCount;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    /** 1 启用 0 停用（售罄自动置 0） */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
