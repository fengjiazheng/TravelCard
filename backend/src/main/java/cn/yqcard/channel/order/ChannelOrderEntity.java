package cn.yqcard.channel.order;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 团购单 t_channel_order。
 *
 * <p>表里没有 version 列：状态流转（提交 0→1、收款确认 1→2）用带条件的 UPDATE 并检查影响行数，防并发重复提交。
 */
@Data
@TableName("t_channel_order")
public class ChannelOrderEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 团购单号 GH + yyyyMMdd + 5 位序号 */
    private String orderNo;
    private Long channelId;
    /** 冗余单位名称 */
    private String channelName;
    private Long productId;
    private Integer cardQty;
    /** 阶梯单价 */
    private BigDecimal unitPrice;
    private BigDecimal totalAmount;
    /** 1 兑换码 2 名单开卡 */
    private Integer deliverMode;
    /** 1 工会 H5 自助下单 2 运营后台代下单 */
    private Integer source;
    /** 0 待提交 1 待付款 2 执行中 3 已完成 4 已取消 */
    private Integer status;
    /** 1 对公转账 */
    private Integer payType;
    /** 0 待付款 1 已确认 */
    private Integer payStatus;
    /** 收款确认时间 */
    private LocalDateTime payTime;
    /** 实收金额（如实登记，与订单金额不符由商务处理） */
    private BigDecimal payAmount;
    /** 回单 / 流水凭证 URL */
    private String payVoucher;
    private String contractFileUrl;
    private String invoiceTitle;
    private String invoiceTaxNo;
    /** 1 增值税专用发票 2 普通发票 */
    private Integer invoiceType;
    /** 0 未开 1 已开 */
    private Integer invoiceStatus;
    /** 兑换码兑换截止日（生成兑换码时回写） */
    private LocalDate redeemExpireDate;
    /** 已激活卡数（统计冗余列，由名单导入维护；进度接口以 t_card 实时统计为准） */
    private Integer activatedCount;
    /** 备注（如线下合同号） */
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
