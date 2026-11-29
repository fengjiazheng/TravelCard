package cn.yqcard.settle.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 结算单 t_settle_statement（月 × 商户，一张单多个版本，文档 6.3.7）。
 *
 * <p>{@code version} 是重出单版本号（业务字段），不是乐观锁版本；状态流转一律用
 * {@code UPDATE … WHERE id=? AND status=?} 做条件更新，影响行数为 0 即状态已被并发修改。
 */
@Data
@TableName("t_settle_statement")
public class SettleStatementEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long merchantId;
    private String merchantName;
    /** 结算月份 yyyy-MM */
    private String settleMonth;
    /** 重出单版本号，红字冲减重出后 +1 */
    private Integer version;
    /** 当月有效核销次数 */
    private Integer verifyCount;
    /** 出单时的合同单价快照 */
    private BigDecimal unitPrice;
    /** 按次金额 = Σ 核销记录单价快照 */
    private BigDecimal countAmount;
    /** 红字冲减合计（≤ 0） */
    private BigDecimal adjustAmount;
    /** 封顶核减合计（≤ 0） */
    private BigDecimal capDeduction;
    /** 应结金额 = countAmount + adjustAmount + capDeduction */
    private BigDecimal payableAmount;
    /** 0 草稿 1 待确认 2 已确认 3 已付款 4 有异议 */
    private Integer status;
    /** 确认方式 1 主动确认 2 逾期默认确认 */
    private Integer confirmType;
    private LocalDateTime confirmTime;
    /** 确认截止日：首次出单为结算月份次月 N 日；重出单为重出日 + 5 天 */
    private LocalDate confirmDeadline;
    private String objectionReason;
    private LocalDateTime objectionTime;
    /** 异议涉及的核销记录 id 数组（JSON 字符串） */
    private String objectionRecordIds;
    /** 复核轮次，最多 2 轮 */
    private Integer reviewRounds;
    private LocalDateTime payTime;
    private String payVoucher;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
