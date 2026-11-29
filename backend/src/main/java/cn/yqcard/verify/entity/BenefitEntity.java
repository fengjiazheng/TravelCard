package cn.yqcard.verify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 权益配置（商户 × 卡产品）t_benefit（文档 6.3.4）。【基座文件，只读】
 *
 * <p>exclude_dates 是 JSON 列（如 ["10-01~10-07"]），用 {@link JacksonTypeHandler} 映射为字符串列表。
 */
@Data
@TableName(value = "t_benefit", autoResultMap = true)
public class BenefitEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long merchantId;
    private Long productId;
    /** 1 免首道门票 2 折扣 3 免费体验 */
    private Integer benefitType;
    /** 折扣率（benefit_type=2 时用，如 0.80） */
    private BigDecimal discountRate;
    /** 每日限次 */
    private Integer limitPerDay;
    /** 年度限次，0 表示不限 */
    private Integer limitPerYear;
    /** 不可用日期段，如 "10-01~10-07" */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> excludeDates;
    /** 结算单价（元 / 次），签合同时锁定；核销时原样抄到核销记录上 */
    private BigDecimal settlePrice;
    private LocalDate validFrom;
    private LocalDate validTo;
    /** 持卡人端展示的权益说明 */
    private String benefitDesc;
    /** 最近一次单价变更的单号 */
    private String changeOrderNo;
    /** 最近一次单价变更的生效日期 */
    private LocalDate changeEffectiveDate;
    /** 1 启用 0 停用 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
