package cn.yqcard.framework.spi;

import cn.yqcard.framework.spi.SpiModels.BillableRecord;

import java.time.LocalDate;
import java.util.List;

/** 核销记录查询与结算标记（verify 模块实现）。被 settle 模块调用。 */
public interface VerifyRecordSpi {
    /** 某商户在 [from, to] 内有效、计费、未结算的核销记录（结算出单用）。 */
    List<BillableRecord> findBillable(long merchantId, LocalDate from, LocalDate to);

    /** 某卡自 since 起全部有效、计费的核销记录，按核销时间升序（封顶核减算法用）。 */
    List<BillableRecord> findBillableByCardSince(long cardId, LocalDate since);

    /**
     * 在 [from, to] 内有有效计费核销的卡 id（去重）。
     * <b>不按是否已挂结算单过滤</b>：结算出单后预览仍要能回看超封顶清单。
     */
    List<Long> findCardIdsWithBillableInRange(LocalDate from, LocalDate to);

    /** 把核销记录挂到结算单上（statement_id）。 */
    void attachStatement(List<Long> recordIds, long statementId);

    /** 结算单付款后：这些记录 settle_status = 1。 */
    void markSettled(long statementId);
}
