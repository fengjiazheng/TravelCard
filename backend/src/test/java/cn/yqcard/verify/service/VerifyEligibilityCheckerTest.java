package cn.yqcard.verify.service;

import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 共享校验里的纯函数：不可用日期段（含跨年段）、权益文案。 */
class VerifyEligibilityCheckerTest extends VerifyTestBase {

    @Test
    void excludeDateRanges() {
        assertThat(VerifyEligibilityChecker.isExcluded(null, LocalDate.of(2026, 10, 1))).isFalse();
        assertThat(VerifyEligibilityChecker.isExcluded(List.of(), LocalDate.of(2026, 10, 1))).isFalse();
        List<String> ranges = List.of("10-01~10-07", "05-01");
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 9, 30))).isFalse();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 10, 1))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 10, 7))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 10, 8))).isFalse();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2027, 5, 1))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2027, 5, 2))).isFalse();
    }

    @Test
    void crossYearRangeAndMalformedEntries() {
        List<String> ranges = List.of("12-25~01-05", "not-a-date", "", "13-01~13-02");
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 12, 25))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 12, 31))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2027, 1, 5))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2027, 1, 6))).isFalse();
        assertThat(VerifyEligibilityChecker.isExcluded(ranges, LocalDate.of(2026, 12, 24))).isFalse();
        assertThat(VerifyEligibilityChecker.isExcluded(List.of("10-01 ~ 10-07"), LocalDate.of(2026, 10, 3))).isTrue();
        assertThat(VerifyEligibilityChecker.isExcluded(List.of("10-01～10-07"), LocalDate.of(2026, 10, 3))).isTrue();
    }

    @Test
    void benefitTextFollowsDocWording() {
        assertThat(VerifyEligibilityChecker.benefitText(benefit(1, null, 1, 0))).isEqualTo("免首道门票 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(1, null, 2, 12))).isEqualTo("免首道门票 · 每日 2 次 · 每年 12 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(3, null, 1, 0))).isEqualTo("免费体验 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(2, null, 1, 0))).isEqualTo("折扣 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(2, new BigDecimal("0.80"), 1, 0))).isEqualTo("持卡享 8 折 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(2, new BigDecimal("0.75"), 1, 0))).isEqualTo("持卡享 7.5 折 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(2, new BigDecimal("0.885"), 1, 0))).isEqualTo("持卡享 8.9 折 · 每日 1 次");
        assertThat(VerifyEligibilityChecker.benefitText(benefit(2, new BigDecimal("1.00"), 1, 0))).isEqualTo("持卡享 10 折 · 每日 1 次");
    }

    private static BenefitBrief benefit(int type, BigDecimal rate, int perDay, int perYear) {
        return new BenefitBrief(1L, 1L, 1L, type, rate, perDay, perYear, List.of(), new BigDecimal("25.00"),
                null, null, null, 1);
    }
}
