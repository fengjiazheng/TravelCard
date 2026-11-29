package cn.yqcard.channel.redeem;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 兑换码 t_redeem_code。码明文存储（需要导出给工会分发），接口只返回掩码，完整码只在导出文件里。
 *
 * <p>表里没有 version 列：状态流转用带条件的 UPDATE（WHERE status = 0）保证并发与幂等。
 */
@Data
@TableName("t_redeem_code")
public class RedeemCodeEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 12 位兑换码，字符集去掉 O I L 与 0 1 */
    @JsonIgnore
    @ToString.Exclude
    private String code;
    private Long channelOrderId;
    private Long productId;
    private String batchNo;
    /** 0 未使用 1 已使用 2 已作废 */
    private Integer status;
    /** 兑换后生成的卡 id */
    private Long cardId;
    /** 兑换截止时间（截止日当天 23:59:59） */
    private LocalDateTime expireTime;
    private LocalDateTime usedTime;
    private LocalDateTime invalidTime;
    /** 作废原因：超兑换截止 / 领取后 90 天未实名 */
    private String invalidReason;
    private LocalDateTime createTime;
}
