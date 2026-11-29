package cn.yqcard.settle.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * 超封顶清单中的一张卡（文档 5.9.4）。
 *
 * @param totalCount        自有效期起算以来的累计核销次数
 * @param totalAmount       累计金额
 * @param overCap           超出封顶 = 累计金额 − 封顶额
 * @param suggestDeduction  建议核减额（本次出单月份落在封顶之后的金额）
 * @param byMerchant        建议核减额的分景区明细
 */
public record SettleCapCardVo(Long cardId, String cardNoTail, String holderMask, Integer totalCount,
                              BigDecimal totalAmount, BigDecimal overCap, BigDecimal suggestDeduction,
                              List<ByMerchant> byMerchant) {

    /** 分景区明细。 */
    public record ByMerchant(Long merchantId, String merchantName, BigDecimal amount) {
    }
}
