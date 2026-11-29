package cn.yqcard.verify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商户（景区）t_merchant（文档 6.3.4）。【基座文件，只读】
 */
@Data
@TableName("t_merchant")
public class MerchantEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String merchantName;
    /** 1 景区 2 餐饮 3 住宿 4 娱乐 5 购物（本期只有 1） */
    private Integer merchantType;
    /** 档位 A / B / C / D */
    private String tier;
    private String regionName;
    private String address;
    private BigDecimal lng;
    private BigDecimal lat;
    private String openTime;
    private String phone;
    /** 图片 URL，逗号分隔 */
    private String coverImgs;
    private String intro;
    private Integer sort;
    /** 1 启用 0 停用 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
