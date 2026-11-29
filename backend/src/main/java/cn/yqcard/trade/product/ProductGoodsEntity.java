package cn.yqcard.trade.product;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 替身商品表 t_goods：文档约定卡产品在「现有商品表」里只占类型、名称、价格、状态 4 个字段，
 * 新增产品（#52）时在同一事务内插入一行（product_type=2 权益卡），goods_id 回填到 t_card_product。
 */
@Data
@TableName("t_goods")
public class ProductGoodsEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 1 普通商品 2 权益卡 */
    private Integer productType;
    private String name;
    /** 展示价（卡产品不用，固定 0.00，价格在 t_price_rule） */
    private BigDecimal price;
    /** 1 上架 0 下架 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
