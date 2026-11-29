package cn.yqcard.card.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 卡实例 t_card（文档 6.3.3，核心表）。状态流转见 5.12 卡状态机。
 *
 * <p>乐观锁：所有卡状态变更必须带 version 条件（文档 6.5）。注意 INSERT 后实体里的 version 仍是 null，
 * MyBatis-Plus 的 updateById 只有在 version 非 null 时才加版本条件 —— 需要乐观锁时请先 selectById 再改，
 * 或用 LambdaUpdateWrapper 显式 eq(CardEntity::getVersion, v)，并检查影响行数（0 行 = 版本冲突 / 状态已变）。
 *
 * <p>t_card.settled_amount 为二期预留，本期不写，实体里故意不映射。
 */
@Data
@TableName("t_card")
public class CardEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 卡号：YQ + 开卡年份后两位 + 8 位序列（= id 左补零），如 YQ2600001234 */
    private String cardNo;
    private Long productId;
    /** 来源订单（自购 / 续费）；批量开卡 / 兑换码为空 */
    private Long orderId;
    /** 同一订单内的卡序号，uk_order_seq(order_id, seq_no) 防重复开卡 */
    private Integer seqNo;
    /** 来源团购单（兑换码 / 批量开卡） */
    private Long channelOrderId;
    private Long channelId;
    /** 1 工会 2 市民 3 学生 */
    private Integer channelType;
    /** 1 个人自购 2 兑换码 3 批量开卡 */
    private Integer sourceType;
    /** 实名人 id（t_card_holder.id），未实名为空 */
    private Long holderId;
    /** 0 待实名 1 有效 2 已过期 3 已冻结 4 已退款 5 审核中 6 已作废 */
    private Integer status;
    /** 待实名截止日 = 开卡 / 领取日 + 90 天 */
    private LocalDate realnameDeadline;
    /** 有效期起算日（自购 = 激活日；兑换码 = 领取日；批量开卡 = 开卡日） */
    private LocalDate startDate;
    private LocalDateTime activateTime;
    /** 到期日 = start_date + 364 天；续费时更新 */
    private LocalDate expireDate;
    /** 累计核销次数，核销 +1、撤销 -1 */
    private Integer verifyCount;
    private LocalDateTime lastVerifyTime;
    /** 最近一次冻结原因 */
    private String freezeReason;
    @Version
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
