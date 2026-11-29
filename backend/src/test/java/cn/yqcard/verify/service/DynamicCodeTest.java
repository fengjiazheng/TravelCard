package cn.yqcard.verify.service;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 动态码算法（文档 5.5.1）：格式、与基座独立实现交叉一致、时间片容差、3005 / 3006 区分、密钥轮换。 */
class DynamicCodeTest extends VerifyTestBase {

    @Autowired
    private DynamicCodeService service;
    @Autowired
    private ParamService paramService;

    private long ttl() {
        return paramService.getInt("code.ttl_seconds");
    }

    private long currentSlice() {
        return cn.yqcard.common.Yq.epochSecond() / ttl();
    }

    @Test
    void codeForMatchesDocFormatAndIsDeterministic() {
        String cardNo = uniqueCardNo();
        String code = service.codeFor(cardNo, 123456789L);
        assertThat(code).matches("^[A-Z2-7]{12}$");
        assertThat(service.codeFor(cardNo, 123456789L)).isEqualTo(code);
        assertThat(service.codeFor(cardNo, 123456790L)).isNotEqualTo(code);
        assertThat(service.codeFor(cardNo + "X", 123456789L)).isNotEqualTo(code);
    }

    @Test
    void issueGroupsCodeAndComputesExpireAt() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        DynamicCodeService.Issued issued = service.issue(cardNo);
        assertThat(issued.cardNo()).isEqualTo(cardNo);
        assertThat(issued.code()).matches("^[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}$");
        assertThat(issued.raw()).hasSize(12).matches("^[A-Z2-7]{12}$");
        assertThat(issued.code()).isEqualTo(issued.raw().substring(0, 4) + "-" + issued.raw().substring(4, 8) + "-"
                + issued.raw().substring(8, 12));
        assertThat(issued.ttlSeconds()).isEqualTo(ttl());
        assertThat(issued.expireAt()).isEqualTo((issued.slice() + 1) * ttl());
        assertThat(issued.expireAt()).isGreaterThan(cn.yqcard.common.Yq.epochSecond());
        assertThat(issued.slice()).isBetween(currentSlice() - 1, currentSlice());
        assertThat(issued.raw()).isEqualTo(service.codeFor(cardNo, issued.slice()));
        // 卡号归一化：小写 / 前后空白得到同一个码
        DynamicCodeService.Issued lower = service.issue(" " + cardNo.toLowerCase() + " ");
        assertThat(lower.cardNo()).isEqualTo(cardNo);
        assertThat(lower.slice()).isEqualTo(issued.slice());
        assertThat(lower.raw()).isEqualTo(issued.raw());
    }

    @Test
    void crossValidatesWithIndependentImplementation() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        for (long offset = -1; offset <= 1; offset++) {
            String expected = dynamicCode(cardNo, offset);
            long slice = currentSlice() + offset;
            assertThat(service.codeFor(cardNo, slice)).isEqualTo(expected.replace("-", ""));
        }
        DynamicCodeService.Issued issued = service.issue(cardNo);
        assertThat(issued.code()).isEqualTo(dynamicCode(cardNo, 0));
    }

    @Test
    void verifyAcceptsCurrentAndNeighbourSlices() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        for (long offset = -1; offset <= 1; offset++) {
            long slice = currentSlice() + offset;
            String code = service.codeFor(cardNo, slice);
            assertThat(service.verify(cardNo, code)).as("offset " + offset).isEqualTo(slice);
            assertThat(service.verify(cardNo, DynamicCodeService.group(code))).isEqualTo(slice);
        }
    }

    @Test
    void verifyNormalizesInput() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        long slice = currentSlice();
        String raw = service.codeFor(cardNo, slice);
        assertThat(service.verify(" " + cardNo.toLowerCase() + " ",
                " " + raw.toLowerCase().substring(0, 4) + "-" + raw.substring(4, 8) + " " + raw.substring(8) + " "))
                .isEqualTo(slice);
    }

    @Test
    void fiveMinuteOldCodeIsExpired() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        // 用例 #4：5 分钟前的码 → 3006
        String old = service.codeFor(cardNo, currentSlice() - 10);
        assertThatThrownBy(() -> service.verify(cardNo, old))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CODE_EXPIRED.code()));
        // 回看范围边界（−21 片）仍判过期
        assertThatThrownBy(() -> service.verify(cardNo, service.codeFor(cardNo, currentSlice() - 21)))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CODE_EXPIRED.code()));
        // 超出回看范围（−22 片）→ 当作无效
        assertThatThrownBy(() -> service.verify(cardNo, service.codeFor(cardNo, currentSlice() - 22)))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CODE_INVALID.code()));
    }

    @Test
    void invalidOrFutureCodeIsRejected() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        String cardNo = uniqueCardNo();
        assertThatThrownBy(() -> service.verify(cardNo, "ABC")).hasMessage(ErrorCode.CODE_INVALID.message());
        assertThatThrownBy(() -> service.verify(cardNo, "ABCDEFG23456")).hasMessage(ErrorCode.CODE_INVALID.message());
        assertThatThrownBy(() -> service.verify(cardNo, "ABCDEFG2345!")).hasMessage(ErrorCode.CODE_INVALID.message());
        assertThatThrownBy(() -> service.verify(cardNo, "180-1890-1234")).hasMessage(ErrorCode.CODE_INVALID.message());
        assertThatThrownBy(() -> service.verify(cardNo, null)).hasMessage(ErrorCode.CODE_INVALID.message());
        assertThatThrownBy(() -> service.verify(cardNo, "ZZZZZZZZZZZZ")).hasMessage(ErrorCode.CODE_INVALID.message());
        // 未来 +2 片（容差之外）
        assertThatThrownBy(() -> service.verify(cardNo, service.codeFor(cardNo, currentSlice() + 2)))
                .hasMessage(ErrorCode.CODE_INVALID.message());
        // 别的卡的码
        assertThatThrownBy(() -> service.verify(cardNo, service.codeFor(uniqueCardNo(), currentSlice())))
                .hasMessage(ErrorCode.CODE_INVALID.message());
    }

    @Test
    void blankCardNoIsParamError() {
        assertThatThrownBy(() -> service.issue(" "))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PARAM.code()));
    }

    @Test
    void keysRotateFirstIssuesAllVerify() throws Exception {
        VerifyFixtures.awaitFreshSlice(ttl());
        ParamService ps = paramService;
        DynamicCodeService rotated = new DynamicCodeService(List.of("key-old", "key-new"), ps);
        DynamicCodeService oldOnly = new DynamicCodeService(List.of("key-old"), ps);
        DynamicCodeService newOnly = new DynamicCodeService(List.of("key-new"), ps);
        DynamicCodeService other = new DynamicCodeService(List.of("key-3"), ps);

        String cardNo = uniqueCardNo();
        // 第一把用于签发
        assertThat(rotated.issue(cardNo).raw()).isEqualTo(oldOnly.codeFor(cardNo, currentSlice()));
        assertThat(rotated.codeFor(cardNo, 7L)).isEqualTo(oldOnly.codeFor(cardNo, 7L));
        // 两把都能验（轮换期新旧并行）
        assertThat(rotated.verify(cardNo, oldOnly.codeFor(cardNo, currentSlice()))).isEqualTo(currentSlice());
        assertThat(rotated.verify(cardNo, newOnly.codeFor(cardNo, currentSlice()))).isEqualTo(currentSlice());
        // 第三把不行
        assertThatThrownBy(() -> rotated.verify(cardNo, other.codeFor(cardNo, currentSlice())))
                .hasMessage(ErrorCode.CODE_INVALID.message());
    }

    @Test
    void base32FollowsRfc4648() {
        // RFC 4648 测试向量（无填充）
        assertThat(DynamicCodeService.base32(new byte[0])).isEmpty();
        assertThat(DynamicCodeService.base32("f".getBytes())).isEqualTo("MY======".replace("=", ""));
        assertThat(DynamicCodeService.base32("fo".getBytes())).isEqualTo("MZXQ====".replace("=", ""));
        assertThat(DynamicCodeService.base32("foobar".getBytes())).isEqualTo("MZXW6YTBOI======".replace("=", ""));
    }
}
