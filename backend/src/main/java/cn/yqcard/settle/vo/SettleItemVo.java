package cn.yqcard.settle.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 结算明细行（景区端 #33，导出同源）。
 *
 * @param included 计入结算：核销明细行且对应记录未被逐笔复核标为不计费
 */
public record SettleItemVo(Long id, Integer itemType, String itemName, LocalDateTime verifyTime, String cardNoTail,
                           String holderMask, String operatorName, String verifyTypeName, BigDecimal unitPrice,
                           BigDecimal amount, String remark, Boolean included) {
}
