package cn.yqcard.trade.product;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 价格规则库存的原子扣减与回补（文档 5.1.3）。
 *
 * <p>扣减用带条件的单条 UPDATE，影响行数为 0 即库存不足（5002），不要 select 后再 update。
 * SET 里先算 status 再改 sold_count：MySQL 单表 UPDATE 的赋值从左到右、后出现的列引用的是已更新的值，
 * 把 status 放在前面保证 CASE 里用的是扣减前的 sold_count。
 */
@Mapper
public interface PriceRuleStockMapper {

    /** 下单扣减：售罄（stock_limit > 0 且扣减后 ≥ stock_limit）时顺带把规则置为停用（status=0）。 */
    @Update("UPDATE t_price_rule "
            + "SET status = CASE WHEN stock_limit > 0 AND sold_count + #{qty} >= stock_limit THEN 0 ELSE status END, "
            + "    sold_count = sold_count + #{qty} "
            + "WHERE id = #{id} AND status = 1 "
            + "  AND (stock_limit = 0 OR sold_count + #{qty} <= stock_limit)")
    int deduct(@Param("id") long id, @Param("qty") int qty);

    /** 订单关闭 / 全额退款后回补，不低于 0。 */
    @Update("UPDATE t_price_rule SET sold_count = GREATEST(sold_count - #{qty}, 0) WHERE id = #{id}")
    int release(@Param("id") long id, @Param("qty") int qty);
}
