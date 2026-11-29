package cn.yqcard.verify.service.spi;

import cn.yqcard.framework.spi.VerifyRecordSpi;
import cn.yqcard.framework.spi.SpiModels.BillableRecord;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.VerifyRecordEntity;
import cn.yqcard.verify.mapper.VerifyRecordMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 核销记录查询与结算标记 SPI（结算模块出单 / 封顶核减 / 付款时调用；开发文档 5.9.3、5.9.4）。
 *
 * <p>「可结算」= 有效（status=1）、计费（settle_exclude=0）、未挂结算单（statement_id IS NULL）。
 * 「落在 [from, to]」= verify_date 在区间内，**或**后台补录记录（verify_type=3）的 create_time 日期在区间内——
 * 实现文档「跨月补录归入补录当月结算单」。
 */
@Service
public class VerifyRecordSpiImpl implements VerifyRecordSpi {
    private final VerifyRecordMapper recordMapper;

    public VerifyRecordSpiImpl(VerifyRecordMapper recordMapper) {
        this.recordMapper = recordMapper;
    }

    @Override
    public List<BillableRecord> findBillable(long merchantId, LocalDate from, LocalDate to) {
        return recordMapper.selectList(billable(from, to)
                .eq(VerifyRecordEntity::getMerchantId, merchantId)
                .orderByAsc(VerifyRecordEntity::getVerifyTime)
                .orderByAsc(VerifyRecordEntity::getId))
                .stream().map(VerifyRecordSpiImpl::toBrief).toList();
    }

    @Override
    public List<BillableRecord> findBillableByCardSince(long cardId, LocalDate since) {
        // 封顶累计要回看历史，所以不限 statement_id（已挂单 / 已结算的记录也算）
        return recordMapper.selectList(new LambdaQueryWrapper<VerifyRecordEntity>()
                        .eq(VerifyRecordEntity::getCardId, cardId)
                        .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)
                        .eq(VerifyRecordEntity::getSettleExclude, VerifyTypes.EXCLUDE_NO)
                        .ge(VerifyRecordEntity::getVerifyTime, since.atStartOfDay())
                        .orderByAsc(VerifyRecordEntity::getVerifyTime)
                        .orderByAsc(VerifyRecordEntity::getId))
                .stream().map(VerifyRecordSpiImpl::toBrief).toList();
    }

    @Override
    public List<Long> findCardIdsWithBillableInRange(LocalDate from, LocalDate to) {
        // 结算出单后预览仍要能看到超封顶清单，所以这里不按 statement_id 过滤（已挂单的记录也算）
        return recordMapper.selectObjs(billable(from, to, false)
                        .select(VerifyRecordEntity::getCardId)
                        .groupBy(VerifyRecordEntity::getCardId))
                .stream().filter(o -> o != null).map(o -> ((Number) o).longValue()).toList();
    }

    @Override
    @Transactional
    public void attachStatement(List<Long> recordIds, long statementId) {
        if (recordIds == null || recordIds.isEmpty()) {
            return;
        }
        recordMapper.update(null, new LambdaUpdateWrapper<VerifyRecordEntity>()
                .in(VerifyRecordEntity::getId, recordIds)
                .isNull(VerifyRecordEntity::getStatementId)
                .set(VerifyRecordEntity::getStatementId, statementId));
    }

    @Override
    @Transactional
    public void markSettled(long statementId) {
        recordMapper.update(null, new LambdaUpdateWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getStatementId, statementId)
                .set(VerifyRecordEntity::getSettleStatus, VerifyTypes.SETTLE_YES));
    }

    /** 可结算 + 落在 [from, to]（verify_date 在区间内，或补录记录的 create_time 日期在区间内）。 */
    private static LambdaQueryWrapper<VerifyRecordEntity> billable(LocalDate from, LocalDate to) {
        return billable(from, to, true);
    }

    /** @param unattachedOnly 是否只取未挂结算单的记录（出单用 true；封顶清单用 false，已挂单的也要回看）。 */
    private static LambdaQueryWrapper<VerifyRecordEntity> billable(LocalDate from, LocalDate to, boolean unattachedOnly) {
        LambdaQueryWrapper<VerifyRecordEntity> w = new LambdaQueryWrapper<VerifyRecordEntity>()
                .eq(VerifyRecordEntity::getStatus, VerifyTypes.RECORD_ACTIVE)
                .eq(VerifyRecordEntity::getSettleExclude, VerifyTypes.EXCLUDE_NO);
        if (unattachedOnly) {
            w.isNull(VerifyRecordEntity::getStatementId);
        }
        return w.and(x -> x.between(VerifyRecordEntity::getVerifyDate, from, to)
                .or(y -> y.eq(VerifyRecordEntity::getVerifyType, VerifyTypes.TYPE_SUPPLEMENT)
                        .ge(VerifyRecordEntity::getCreateTime, from.atStartOfDay())
                        .lt(VerifyRecordEntity::getCreateTime, to.plusDays(1).atStartOfDay())));
    }

    private static BillableRecord toBrief(VerifyRecordEntity r) {
        return new BillableRecord(
                r.getId(),
                r.getCardId(),
                r.getCardNo(),
                r.getHolderMask(),
                r.getMerchantId(),
                r.getMerchantName(),
                r.getVerifyTime(),
                r.getVerifyType(),
                r.getSettlePrice());
    }
}
