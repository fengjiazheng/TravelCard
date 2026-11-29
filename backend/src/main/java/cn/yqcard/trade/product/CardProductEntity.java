package cn.yqcard.trade.product;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 卡产品 t_card_product（文档 6.3.1）。商品表 t_goods 只占类型、名称、价格、状态，其余配置在本表。
 */
@Data
@TableName("t_card_product")
public class CardProductEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 关联现有商品表（替身 t_goods）id */
    private Long goodsId;
    private String productName;
    /** 有效期天数（自然日，含起算当日），默认 365 */
    private Integer validDays;
    /** 待实名有效期（天），默认 90 */
    private Integer realnameLimitDays;
    /** 权益说明（购卡页展示，须与合同一致） */
    private String benefitDesc;
    private String usageRules;
    /** 退改规则文案（与 5.8 一致） */
    private String refundRuleText;
    /** 1 上架 0 下架 */
    private Integer status;
    /** 排序，越小越靠前 */
    private Integer sort;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
