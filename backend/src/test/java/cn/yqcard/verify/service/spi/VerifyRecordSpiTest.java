package cn.yqcard.verify.service.spi;

import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.VerifyRecordSpi;
import cn.yqcard.framework.spi.SpiModels.BillableRecord;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** VerifyRecordSpi：结算出单取数口径（有效 + 计费 + 未挂单 + 落在区间；跨月补录归补录当月）、挂单、标记已结算。 */
class VerifyRecordSpiTest extends VerifyTestBase {

    @Autowired
    private VerifyRecordSpi verifyRecordSpi;

    private long newCard() {
        return insertCard(uniqueCardNo(), insertHolder("mock_spi_" + System.nanoTime()), 1);
    }

    @Test
    void realImplementationIsWired() {
        assertThat(verifyRecordSpi).isInstanceOf(VerifyRecordSpiImpl.class);
    }

    @Test
    void findBillableReturnsOnlyActiveBillableUnattachedRecordsInRange() {
        LocalDate monthStart = Yq.today().withDayOfMonth(1);
        LocalDate lastMonthMid = monthStart.minusDays(15);
        long cardA = newCard();
        String noA = cardSpi.findById(cardA).orElseThrow().cardNo();
        long cardF = newCard();
        String noF = cardSpi.findById(cardF).orElseThrow().cardNo();

        long active = VerifyFixtures.insertActiveRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, Yq.today().atTime(10, 0), 1);
        LocalDate yesterday = Yq.today().minusDays(1);
        long cancelled = VerifyFixtures.insertRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, yesterday.atTime(11, 0), 1,
                VerifyTypes.RECORD_ACTIVE, yesterday, "25.00");
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);
        // 不计费 / 已挂单的记录核销日在本月（active_date 用别的日子，避开唯一索引）
        LocalDate monthDay2 = monthStart.plusDays(2);
        LocalDate monthDay3 = monthStart.plusDays(3);
        long excluded = VerifyFixtures.insertRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, monthDay2.atTime(12, 0), 1,
                VerifyTypes.RECORD_ACTIVE, monthDay2, "25.00");
        jdbc.update("UPDATE t_verify_record SET settle_exclude = 1 WHERE id = ?", excluded);
        long attached = VerifyFixtures.insertRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, monthDay3.atTime(13, 0), 1,
                VerifyTypes.RECORD_ACTIVE, monthDay3, "25.00");
        jdbc.update("UPDATE t_verify_record SET statement_id = 77 WHERE id = ?", attached);
        long otherMerchant = VerifyFixtures.insertActiveRecord(jdbc, cardA, noA, 2, "藏山景区", 0, Yq.today().atTime(14, 0), 1);
        // 上月补录：verify_date 在上月、create_time 在本月 → 归入本月结算单
        long crossMonth = VerifyFixtures.insertActiveRecord(jdbc, cardF, noF, 1, "娘子关景区", 0, lastMonthMid.atTime(9, 0), 3);
        jdbc.update("UPDATE t_verify_record SET create_time = ? WHERE id = ?", monthStart.plusDays(1).atTime(9, 0), crossMonth);
        // 普通记录：verify_date 在上月、create_time 在本月 → 不算本月
        long lastMonthNormal = VerifyFixtures.insertActiveRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, lastMonthMid.atTime(15, 0), 1);
        jdbc.update("UPDATE t_verify_record SET create_time = ? WHERE id = ?", monthStart.plusDays(1).atTime(9, 0), lastMonthNormal);

        LocalDate monthEnd = Yq.today().with(java.time.temporal.TemporalAdjusters.lastDayOfMonth());
        List<BillableRecord> thisMonth = verifyRecordSpi.findBillable(1, monthStart, monthEnd);
        assertThat(thisMonth).extracting(BillableRecord::recordId).containsExactly(crossMonth, active);
        BillableRecord first = thisMonth.get(1);
        assertThat(first.cardId()).isEqualTo(cardA);
        assertThat(first.cardNo()).isEqualTo(noA);
        assertThat(first.holderMask()).isEqualTo("张 *");
        assertThat(first.merchantId()).isEqualTo(1L);
        assertThat(first.merchantName()).isEqualTo("娘子关景区");
        assertThat(first.verifyTime()).isEqualTo(Yq.today().atTime(10, 0));
        assertThat(first.verifyType()).isEqualTo(1);
        assertThat(first.settlePrice().compareTo(new BigDecimal("25.00"))).isZero();

        // 上月区间按 verify_date 也会返回那条补录（挂单后即排除，这是预期的）
        LocalDate lastMonthStart = monthStart.minusMonths(1).withDayOfMonth(1);
        LocalDate lastMonthEnd = monthStart.minusDays(1);
        List<Long> last = verifyRecordSpi.findBillable(1, lastMonthStart, lastMonthEnd)
                .stream().map(BillableRecord::recordId).toList();
        assertThat(last).containsExactly(crossMonth, lastMonthNormal);

        // 别的商户 / 不存在的商户
        assertThat(verifyRecordSpi.findBillable(2, monthStart, monthEnd)).extracting(BillableRecord::recordId)
                .containsExactly(otherMerchant);
        assertThat(verifyRecordSpi.findBillable(999, monthStart, monthEnd)).isEmpty();
    }

    @Test
    void findBillableByCardSinceIncludesAttachedAndSettledHistory() {
        long cardId = newCard();
        String cardNo = cardSpi.findById(cardId).orElseThrow().cardNo();
        LocalDate since = Yq.today().minusDays(10);
        long settled = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, since.plusDays(1).atTime(10, 0), 1);
        jdbc.update("UPDATE t_verify_record SET statement_id = 5, settle_status = 1 WHERE id = ?", settled);
        long attached = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", 0, since.plusDays(2).atTime(10, 0), 1);
        jdbc.update("UPDATE t_verify_record SET statement_id = 6 WHERE id = ?", attached);
        long fresh = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 3, "冠山景区", 0, Yq.today().atTime(10, 0), 2);
        long cancelled = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 4, "固关长城", 0, since.plusDays(3).atTime(10, 0), 1);
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);
        long excluded = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 5, "翠枫山", 0, since.plusDays(4).atTime(10, 0), 1);
        jdbc.update("UPDATE t_verify_record SET settle_exclude = 1 WHERE id = ?", excluded);
        long tooOld = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, since.minusDays(1).atTime(10, 0), 1);

        List<BillableRecord> rows = verifyRecordSpi.findBillableByCardSince(cardId, since);
        assertThat(rows).extracting(BillableRecord::recordId).containsExactly(settled, attached, fresh);
        assertThat(verifyRecordSpi.findBillableByCardSince(cardId, Yq.today())).extracting(BillableRecord::recordId)
                .containsExactly(fresh);
    }

    @Test
    void findCardIdsWithBillableInRangeIsDistinctAcrossMerchants() {
        LocalDate today = Yq.today();
        long cardA = newCard();
        String noA = cardSpi.findById(cardA).orElseThrow().cardNo();
        long cardB = newCard();
        String noB = cardSpi.findById(cardB).orElseThrow().cardNo();
        VerifyFixtures.insertActiveRecord(jdbc, cardA, noA, 1, "娘子关景区", 0, today.atTime(10, 0), 1);
        VerifyFixtures.insertActiveRecord(jdbc, cardA, noA, 2, "藏山景区", 0, today.atTime(11, 0), 1);
        VerifyFixtures.insertActiveRecord(jdbc, cardB, noB, 1, "娘子关景区", 0, today.atTime(12, 0), 1);
        long cancelled = VerifyFixtures.insertActiveRecord(jdbc, cardB, noB, 3, "冠山景区", 0, today.atTime(13, 0), 1);
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);

        List<Long> ids = verifyRecordSpi.findCardIdsWithBillableInRange(today, today);
        assertThat(ids).containsExactlyInAnyOrder(cardA, cardB);
        assertThat(verifyRecordSpi.findCardIdsWithBillableInRange(today.minusDays(40), today.minusDays(30))).isEmpty();
    }

    @Test
    void attachStatementAndMarkSettled() {
        LocalDate today = Yq.today();
        long cardId = newCard();
        String cardNo = cardSpi.findById(cardId).orElseThrow().cardNo();
        long r1 = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, today.atTime(10, 0), 1);
        long r2 = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", 0, today.atTime(11, 0), 1);
        long already = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 3, "冠山景区", 0, today.atTime(12, 0), 1);
        jdbc.update("UPDATE t_verify_record SET statement_id = 77 WHERE id = ?", already);

        verifyRecordSpi.attachStatement(List.of(), 99);
        verifyRecordSpi.attachStatement(List.of(r1, r2, already), 99);
        assertThat(statementOf(r1)).isEqualTo(99L);
        assertThat(statementOf(r2)).isEqualTo(99L);
        assertThat(statementOf(already)).isEqualTo(77L);

        verifyRecordSpi.markSettled(99);
        assertThat(settleStatusOf(r1)).isEqualTo(VerifyTypes.SETTLE_YES);
        assertThat(settleStatusOf(r2)).isEqualTo(VerifyTypes.SETTLE_YES);
        assertThat(settleStatusOf(already)).isEqualTo(VerifyTypes.SETTLE_NO);

        // 挂单后不再可结算；但封顶清单要能回看已挂单的记录
        assertThat(verifyRecordSpi.findBillable(1, today, today)).isEmpty();
        assertThat(verifyRecordSpi.findCardIdsWithBillableInRange(today, today)).containsExactly(cardId);
    }

    @Test
    void recordsSinceBeforeCardStartAreStillReturnedByDate() {
        // findBillableByCardSince 只按 verify_time ≥ since 当天 00:00，不限 statement_id
        long cardId = newCard();
        String cardNo = cardSpi.findById(cardId).orElseThrow().cardNo();
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, Yq.today().atStartOfDay(), 1);
        assertThat(verifyRecordSpi.findBillableByCardSince(cardId, Yq.today())).hasSize(1);
        assertThat(verifyRecordSpi.findBillableByCardSince(cardId, Yq.today().plusDays(1))).isEmpty();
    }

    private Long statementOf(long id) {
        return jdbc.queryForObject("SELECT statement_id FROM t_verify_record WHERE id = ?", Long.class, id);
    }

    private Integer settleStatusOf(long id) {
        return jdbc.queryForObject("SELECT settle_status FROM t_verify_record WHERE id = ?", Integer.class, id);
    }
}
