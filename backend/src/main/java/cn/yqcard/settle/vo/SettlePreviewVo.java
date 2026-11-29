package cn.yqcard.settle.vo;

import java.math.BigDecimal;
import java.util.List;

/** 结算预览（后台 #79）。 */
public record SettlePreviewVo(List<SettlePreviewStatementVo> statements, List<SettleCapCardVo> capList,
                              BigDecimal capTotal) {

    /**
     * 按商户汇总的结算单。未出单的商户 id 为 null、generated=false，金额为按核销记录试算的结果。
     */
    public record SettlePreviewStatementVo(Long id, boolean generated, Long merchantId, String merchantName,
                                           Integer verifyCount, BigDecimal unitPrice, BigDecimal countAmount,
                                           BigDecimal adjustAmount, BigDecimal capDeduction, BigDecimal payableAmount,
                                           Integer status, String statusName) {
    }
}
