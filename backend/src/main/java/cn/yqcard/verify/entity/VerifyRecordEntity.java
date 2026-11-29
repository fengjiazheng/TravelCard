package cn.yqcard.verify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 核销记录 t_verify_record（文档 6.3.5，结算依据，永不删除）。【基座文件，只读】
 *
 * <p>注意：
 * <ul>
 *   <li>active_date 是唯一索引 uk_card_merchant_active(card_id, merchant_id, active_date) 的组成部分：
 *       有效记录 = verify_date，撤销后置 NULL 释放占位。MyBatis-Plus 的 updateById 不会把 null 写入库，
 *       置空请用 LambdaUpdateWrapper.set(VerifyRecordEntity::getActiveDate, null)。</li>
 *   <li>本表没有 update_time；cap_flag 为二期预留，本期不写，故意不映射。</li>
 *   <li>settle_price 是核销当时的结算单价快照，只抄不算；cap_flag / 金额计算一律不碰。</li>
 * </ul>
 */
@Data
@TableName("t_verify_record")
public class VerifyRecordEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long cardId;
    /** 冗余卡号，结算导出用 */
    private String cardNo;
    /** 核销时的脱敏姓名快照，结算导出用 */
    private String holderMask;
    private Long merchantId;
    /** 冗余商户名，避免结算时联表 */
    private String merchantName;
    /** 核销员账号 id；后台补录为 0 */
    private Long accountId;
    /** 核销时间（补录时为实际核销时间） */
    private LocalDateTime verifyTime;
    /** 核销日期；撤销后保留原值 */
    private LocalDate verifyDate;
    /** 1 扫码 2 手输卡号 3 后台补录 */
    private Integer verifyType;
    /** 动态码时间片，追溯用；手输为空 */
    private Long codeSlice;
    /** 幂等键（客户端 UUID；补录由后台生成） */
    private String requestId;
    /** 1 有效 2 已撤销 */
    private Integer status;
    private LocalDateTime cancelTime;
    /** 撤销原因（误扫 / 未入园 / 设备故障），可带备注 */
    private String cancelReason;
    /** 有效记录 = verify_date，撤销后置 NULL */
    private LocalDate activeDate;
    /** 核销时的结算单价快照（取自 t_benefit.settle_price） */
    private BigDecimal settlePrice;
    /** 逐笔复核：0 计费 1 不计费 */
    private Integer settleExclude;
    private String excludeReason;
    private LocalDateTime excludeTime;
    /** 所属结算单 id */
    private Long statementId;
    /** 0 未结算 1 已结算 */
    private Integer settleStatus;
    /** 补录原因（verify_type=3 时必填） */
    private String supplementReason;
    /** 核销端 IP，复核用 */
    private String ip;
    private LocalDateTime createTime;
}
