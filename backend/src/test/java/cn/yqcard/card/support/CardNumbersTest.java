package cn.yqcard.card.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 卡号规则（文档 5.1.2）。 */
class CardNumbersTest {

    @Test
    void cardNoIsPrefixPlusYearPlusZeroPaddedId() {
        assertThat(CardNumbers.of(1234, 2026)).isEqualTo("YQ2600001234");
        assertThat(CardNumbers.of(1, 2027)).isEqualTo("YQ2700000001");
        assertThat(CardNumbers.of(99999999, 2099)).hasSize(12).isEqualTo("YQ9999999999");
        assertThat(CardNumbers.of(1234, 2026)).matches("^YQ\\d{2}\\d{8}$");
        assertThat(CardNumbers.yearNow()).isGreaterThanOrEqualTo(2026);
    }

    @Test
    void tempCardNoIsShortUniqueAndNotConfusable() {
        String a = CardNumbers.temp();
        String b = CardNumbers.temp();
        assertThat(a).startsWith("T").hasSizeLessThanOrEqualTo(20).isNotEqualTo(b);
        assertThat(a).doesNotStartWith("YQ");
    }
}
