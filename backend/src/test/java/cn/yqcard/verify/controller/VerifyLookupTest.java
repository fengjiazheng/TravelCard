package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;

/** 核销端查卡 #25 扫码查卡、#26 手输查卡（卡状态、动态码、权益 / 节假日 / 年度限次）。 */
class VerifyLookupTest extends VerifyTestBase {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd");

    private static String scan(String cardNo, String code) {
        return "/api/v1/verify/card?cardNo=" + cardNo + "&dynamicCode=" + code;
    }

    private static String byNo(String cardNo) {
        return "/api/v1/verify/card/by-no?cardNo=" + cardNo;
    }

    /** 建持卡人 + 有效卡，返回卡号。 */
    private String newValidCard(String tag) {
        return newCard(tag, 1, Yq.today().minusDays(10), Yq.today().plusDays(300));
    }

    private String newCard(String tag, int status, LocalDate start, LocalDate expire) {
        long holderId = insertHolder("mock_lookup_" + tag);
        String cardNo = uniqueCardNo();
        insertCard(cardNo, holderId, status, start, expire);
        return cardNo;
    }

    @Test
    void scanLookupReturnsHolderAndBenefit() throws Exception {
        String cardNo = newValidCard("ok");
        String token = newTicketToken(1L);

        JsonNode data = data(get(scan(cardNo, dynamicCode(cardNo, 0)), token));
        assertThat(data.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(data.get("holderName").asText()).isEqualTo("张 *");
        assertThat(data.get("cardNoTail").asText()).isEqualTo(cardNo.substring(8));
        assertThat(data.get("status").asInt()).isEqualTo(1);
        assertThat(data.get("statusName").asText()).isEqualTo("有效");
        assertThat(data.get("expireDate").asText()).isEqualTo(Yq.today().plusDays(300).toString());
        assertThat(data.get("benefit").get("text").asText()).isEqualTo("免首道门票 · 每日 1 次");
        assertThat(data.get("benefit").get("benefitType").asInt()).isEqualTo(1);
        assertThat(data.get("benefit").get("benefitTypeName").asText()).isEqualTo("免首道门票");
        assertThat(data.get("benefit").get("limitPerDay").asInt()).isEqualTo(1);
        assertThat(data.get("benefit").get("limitPerYear").asInt()).isZero();
        assertThat(data.get("verifiedToday").asBoolean()).isFalse();
        assertThat(data.has("lastVerifyTime")).isFalse();
        assertThat(data.has("remainThisYear")).isFalse();
        assertThat(data.get("checkType").asText()).isEqualTo("scan");
        assertThat(data.toString()).doesNotContain("amount").doesNotContain("Price");
    }

    @Test
    void manualLookupSkipsCodeAndNormalizesCardNo() throws Exception {
        String cardNo = newValidCard("manual");
        String token = newTicketToken(1L);

        JsonNode data = data(get(byNo(" " + cardNo.toLowerCase()), token));
        assertThat(data.get("checkType").asText()).isEqualTo("manual");
        assertThat(data.get("cardNoTail").asText()).isEqualTo(cardNo.substring(8));

        // 卡号格式不对 → 3001；缺参 → 1001
        assertCode(get(byNo("ABC123"), token), ErrorCode.CARD_NOT_FOUND);
        assertCode(get(byNo(cardNo.substring(1)), token), ErrorCode.CARD_NOT_FOUND);
        assertCode(get(byNo(""), token), ErrorCode.PARAM);
        assertCode(get("/api/v1/verify/card/by-no", token), ErrorCode.PARAM);

        // #25 缺参 → 1001
        assertCode(get("/api/v1/verify/card?cardNo=" + cardNo, token), ErrorCode.PARAM);
        assertCode(get("/api/v1/verify/card?dynamicCode=ABCDEFG23456", token), ErrorCode.PARAM);
        assertCode(get(scan(cardNo, ""), token), ErrorCode.PARAM);
    }

    @Test
    void verifiedTodayAndLastVerifyTimeComeFromRecords() throws Exception {
        String cardNo = newValidCard("today");
        long cardId = cardSpi.findByCardNo(cardNo).orElseThrow().id();
        LocalDateTime todayAt = Yq.today().atTime(9, 12, 33);
        long recordId = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, todayAt, 1);

        JsonNode data = data(get(byNo(cardNo), newTicketToken(1L)));
        assertThat(data.get("verifiedToday").asBoolean()).isTrue();
        assertThat(data.get("lastVerifyTime").asText()).isEqualTo(todayAt.format(DATE_TIME));

        // 已撤销的记录不算
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", recordId);
        data = data(get(byNo(cardNo), newTicketToken(1L)));
        assertThat(data.get("verifiedToday").asBoolean()).isFalse();
        assertThat(data.has("lastVerifyTime")).isFalse();

        // 最近一条有效记录在别的景区：lastVerifyTime 照样给出（任意景区），verifiedToday 只看本景区
        long accountId = insertVerifyAccount(uniqueAccount(), 2L, 1, true);
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", accountId, Yq.today().atTime(8, 0, 0), 2);
        data = data(get(byNo(cardNo), newTicketToken(1L)));
        assertThat(data.get("verifiedToday").asBoolean()).isFalse();
        assertThat(data.get("lastVerifyTime").asText()).isEqualTo(Yq.today().atTime(8, 0, 0).format(DATE_TIME));
    }

    @Test
    void lookupRejectsCardAndCodeProblems() throws Exception {
        String token = newTicketToken(1L);
        assertCode(get(byNo(uniqueCardNo()), token), ErrorCode.CARD_NOT_FOUND);

        String expired = newCard("expired", 1, Yq.today().minusDays(10), Yq.today().minusDays(1));
        JsonNode res = get(byNo(expired), token);
        assertCode(res, ErrorCode.CARD_EXPIRED);
        assertThat(msg(res)).isEqualTo("该卡已过有效期（" + Yq.today().minusDays(1) + "）");

        String unverified = newCard("unverified", 0, Yq.today().minusDays(1), Yq.today().plusDays(300));
        assertCode(get(byNo(unverified), token), ErrorCode.CARD_NOT_REALNAME);
        String frozen = newCard("frozen", 3, Yq.today().minusDays(1), Yq.today().plusDays(300));
        assertCode(get(scan(frozen, dynamicCode(frozen, 0)), token), ErrorCode.CARD_FROZEN);

        // 动态码：无效 → 3005；过期 → 3006；格式不对 → 3005
        String ok = newValidCard("code");
        assertCode(get(scan(ok, "ABCDEFG23456"), token), ErrorCode.CODE_INVALID);
        assertCode(get(scan(ok, dynamicCode(ok, -10)), token), ErrorCode.CODE_EXPIRED);
        assertCode(get(scan(ok, "ABC"), token), ErrorCode.CODE_INVALID);
        // 卡状态先于动态码
        assertCode(get(scan(unverified, "ABC"), token), ErrorCode.CARD_NOT_REALNAME);
    }

    @Test
    void lookupRejectsBenefitProblems() throws Exception {
        String cardNo = newValidCard("benefit");

        // 3009：权益停用
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 5");
        JsonNode res = get(byNo(cardNo), newTicketToken(5L));
        assertCode(res, ErrorCode.NO_BENEFIT);
        assertThat(msg(res)).isEqualTo("该卡不含本景区权益");
        // 没有权益配置的景区
        jdbc.update("DELETE FROM t_benefit WHERE merchant_id = 4");
        assertCode(get(byNo(cardNo), newTicketToken(4L)), ErrorCode.NO_BENEFIT);
        // 权益不在有效期
        jdbc.update("UPDATE t_benefit SET valid_from = ? WHERE merchant_id = 3", Yq.today().plusDays(1));
        assertCode(get(byNo(cardNo), newTicketToken(3L)), ErrorCode.NO_BENEFIT);
        jdbc.update("UPDATE t_benefit SET valid_from = ?, valid_to = ? WHERE merchant_id = 3",
                Yq.today().minusDays(10), Yq.today().minusDays(1));
        assertCode(get(byNo(cardNo), newTicketToken(3L)), ErrorCode.NO_BENEFIT);

        // 3010：今天在不可用日期内
        jdbc.update("UPDATE t_benefit SET exclude_dates = ? WHERE merchant_id = 2",
                "[\"" + Yq.today().format(MONTH_DAY) + "\"]");
        assertCode(get(byNo(cardNo), newTicketToken(2L)), ErrorCode.HOLIDAY_EXCLUDED);
    }

    @Test
    void yearLimitIsPerMerchantAndCountsOnlyActiveRecords() throws Exception {
        String cardNo = newValidCard("year");
        long cardId = cardSpi.findByCardNo(cardNo).orElseThrow().id();
        jdbc.update("UPDATE t_benefit SET limit_per_year = 3 WHERE merchant_id = 2");
        String token = newTicketToken(2L);

        // 今年 1 条有效 → 剩 2
        LocalDate earlierThisYear = Yq.today().withDayOfYear(1);
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", 0, earlierThisYear.atTime(10, 0), 2);
        JsonNode data = data(get(byNo(cardNo), token));
        assertThat(data.get("remainThisYear").asInt()).isEqualTo(2);
        assertThat(data.get("benefit").get("text").asText()).isEqualTo("免首道门票 · 每日 1 次 · 每年 3 次");

        // 已撤销的不计
        long cancelled = VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", 0,
                earlierThisYear.plusDays(1).atTime(10, 0), 2);
        jdbc.update("UPDATE t_verify_record SET status = 2, active_date = NULL WHERE id = ?", cancelled);
        assertThat(data(get(byNo(cardNo), token)).get("remainThisYear").asInt()).isEqualTo(2);

        // 去年的记录不计
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 2, "藏山景区", 0, earlierThisYear.minusDays(1).atTime(10, 0), 2);
        assertThat(data(get(byNo(cardNo), token)).get("remainThisYear").asInt()).isEqualTo(2);

        // 别的景区的记录不计入本景区
        VerifyFixtures.insertActiveRecord(jdbc, cardId, cardNo, 1, "娘子关景区", 0, earlierThisYear.plusDays(2).atTime(10, 0), 1);
        assertThat(data(get(byNo(cardNo), token)).get("remainThisYear").asInt()).isEqualTo(2);

        // 达到上限 → 3008，msg 含 已用/上限
        jdbc.update("UPDATE t_benefit SET limit_per_year = 1 WHERE merchant_id = 2");
        JsonNode res = get(byNo(cardNo), token);
        assertCode(res, ErrorCode.YEAR_LIMIT);
        assertThat(msg(res)).isEqualTo("该卡本年次数已用完（1/1）");
    }

    @Test
    void ticketOnlySeesOwnMerchantBenefit() throws Exception {
        String cardNo = newValidCard("merchant");

        // 景区 6：折扣权益，折扣率为空
        JsonNode data = data(get(byNo(cardNo), newTicketToken(6L)));
        assertThat(data.get("benefit").get("benefitType").asInt()).isEqualTo(2);
        assertThat(data.get("benefit").get("benefitTypeName").asText()).isEqualTo("折扣");
        assertThat(data.get("benefit").get("text").asText()).isEqualTo("折扣 · 每日 1 次");

        jdbc.update("UPDATE t_benefit SET discount_rate = 0.80 WHERE merchant_id = 6");
        assertThat(data(get(byNo(cardNo), newTicketToken(6L))).get("benefit").get("text").asText())
                .isEqualTo("持卡享 8 折 · 每日 1 次");

        // 景区管理员同样可查
        assertThat(data(get(byNo(cardNo), newManagerToken(3L))).get("benefit").get("benefitType").asInt()).isEqualTo(1);
    }

    @Test
    void requiresVerifyToken() throws Exception {
        String cardNo = newValidCard("token");
        assertCode(get(byNo(cardNo), null), ErrorCode.UNAUTHORIZED);
        assertCode(get(byNo(cardNo), userToken("lookup")), ErrorCode.UNAUTHORIZED);
        assertCode(get(byNo(cardNo), operatorToken()), ErrorCode.UNAUTHORIZED);
    }
}
