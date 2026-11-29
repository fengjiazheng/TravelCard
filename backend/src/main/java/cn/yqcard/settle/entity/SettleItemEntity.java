package cn.yqcard.settle.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 结算明细行 t_settle_item（只追加，不删除，文档 6.3.7）。 */
@Data
@TableName("t_settle_item")
public class SettleItemEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long statementId;
    /** 对应核销记录 id；封顶核减汇总行为空 */
    private Long verifyRecordId;
    /** 1 核销明细 2 红字冲减 3 封顶核减 */
    private Integer itemType;
    /** 产生该行的结算单版本号 */
    private Integer version;
    private Long cardId;
    private String cardNoTail;
    /** 脱敏姓名 */
    private String holderMask;
    private LocalDateTime verifyTime;
    private Integer qty;
    private BigDecimal unitPrice;
    /** 金额；红字冲减与封顶核减为负数 */
    private BigDecimal amount;
    private String remark;
    private LocalDateTime createTime;
}
