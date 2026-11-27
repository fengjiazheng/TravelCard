package cn.yqcard.platform.param;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 全局参数 t_sys_param（每行一个参数，键见开发文档附录 C）。 */
@Data
@TableName("t_sys_param")
public class SysParamEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String paramKey;
    private String paramName;
    private String paramValue;
    /** 1 数字 2 文本 3 日期 4 JSON */
    private Integer valueType;
    private BigDecimal minValue;
    private BigDecimal maxValue;
    private String description;
    private Long updateBy;
    private LocalDateTime updateTime;
    private LocalDateTime createTime;
}
