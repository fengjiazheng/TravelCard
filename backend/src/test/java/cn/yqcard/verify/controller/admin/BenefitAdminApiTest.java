package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 后台权益配置 #71 列表、#72 新增 / 编辑（结算单价变更须带变更单号与生效日期；写审计）。 */
class BenefitAdminApiTest extends VerifyTestBase {

    private static Map<String, Object> benefit(long merchantId, long productId, int type, String price) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("merchantId", merchantId);
        body.put("productId", productId);
        body.put("benefitType", type);
        body.put("settlePrice", price);
        return body;
    }

    private static Map<String, Object> edit(long id) {
        return edit(id, 1);
    }

    private static Map<String, Object> edit(long id, long merchantId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("merchantId", merchantId);
        body.put("productId", 1);
        body.put("benefitType", 1);
        return body;
    }

    /** 建一个还没有任何权益配置的景区，供新增权益的用例使用。 */
    private long newMerchant(String token, String name) throws Exception {
        return data(post("/api/v1/admin/merchants", Map.of("merchantName", name), token)).get("id").asLong();
    }

    @Test
    void rolesAreEnforced() throws Exception {
        String fin = financeToken();
        assertCode(get("/api/v1/admin/benefits", fin), ErrorCode.FORBIDDEN);
        assertCode(post("/api/v1/admin/benefits", benefit(1, 1, 1, "25.00"), fin), ErrorCode.FORBIDDEN);
        assertCode(get("/api/v1/admin/benefits", null), ErrorCode.UNAUTHORIZED);
        assertThat(code(get("/api/v1/admin/benefits", operatorToken()))).isZero();
        assertThat(code(get("/api/v1/admin/benefits", superAdminToken()))).isZero();
    }

    @Test
    void listFiltersByMerchantAndProduct() throws Exception {
        String token = operatorToken();
        JsonNode all = data(get("/api/v1/admin/benefits", token));
        assertThat(all.size()).isEqualTo(6);
        assertThat(all.get(0).get("merchantId").asLong()).isEqualTo(1L);
        assertThat(all.get(0).get("id").asLong()).isEqualTo(1L);
        assertThat(all.get(5).get("merchantId").asLong()).isEqualTo(6L);

        JsonNode first = all.get(0);
        assertThat(first.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(first.get("productId").asLong()).isEqualTo(1L);
        assertThat(first.get("benefitType").asInt()).isEqualTo(1);
        assertThat(first.get("benefitTypeName").asText()).isEqualTo("免首道门票");
        assertThat(first.get("limitPerDay").asInt()).isEqualTo(1);
        assertThat(first.get("limitPerYear").asInt()).isZero();
        assertThat(first.get("excludeDates").size()).isEqualTo(1);
        // 后台可见结算单价
        assertThat(first.get("settlePrice").asText()).isEqualTo("25.00");
        assertThat(first.get("status").asInt()).isEqualTo(1);
        assertThat(first.has("changeOrderNo")).isFalse();

        JsonNode byMerchant = data(get("/api/v1/admin/benefits?merchantId=2", token));
        assertThat(byMerchant.size()).isEqualTo(1);
        assertThat(byMerchant.get(0).get("merchantName").asText()).isEqualTo("藏山景区");

        assertThat(data(get("/api/v1/admin/benefits?merchantId=3&productId=1", token)).size()).isEqualTo(1);
        assertThat(data(get("/api/v1/admin/benefits?productId=999", token)).size()).isZero();
        assertThat(data(get("/api/v1/admin/benefits?merchantId=999", token)).size()).isZero();
    }

    @Test
    void createBenefitForNewMerchant() throws Exception {
        String token = operatorToken();
        long merchantId = newMerchant(token, "权益测试景区");

        Map<String, Object> body = benefit(merchantId, 1, 2, "30.00");
        body.put("discountRate", "0.80");
        body.put("limitPerDay", 2);
        body.put("limitPerYear", 5);
        body.put("excludeDates", List.of("01-01", "05-01~05-03"));
        body.put("validFrom", "2026-01-01");
        body.put("validTo", "2026-12-31");
        body.put("benefitDesc", "持卡享 8 折");

        JsonNode res = post("/api/v1/admin/benefits", body, token);
        long id = data(res).get("id").asLong();
        assertThat(id).isGreaterThan(6L);

        BenefitBrief saved = merchantSpi.findBenefit(merchantId, 1).orElseThrow();
        assertThat(saved.id()).isEqualTo(id);
        assertThat(saved.benefitType()).isEqualTo(2);
        assertThat(saved.discountRate().compareTo(new BigDecimal("0.80"))).isZero();
        assertThat(saved.limitPerDay()).isEqualTo(2);
        assertThat(saved.limitPerYear()).isEqualTo(5);
        assertThat(saved.excludeDates()).containsExactly("01-01", "05-01~05-03");
        assertThat(saved.settlePrice().compareTo(new BigDecimal("30.00"))).isZero();
        assertThat(saved.validFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(saved.validTo()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(saved.benefitDesc()).isEqualTo("持卡享 8 折");
        assertThat(saved.status()).isEqualTo(1);

        assertThat(VerifyFixtures.auditCount(jdbc, "benefit_create", id)).isEqualTo(1);
        JsonNode listed = data(get("/api/v1/admin/benefits?merchantId=" + merchantId, token)).get(0);
        assertThat(listed.get("benefitTypeName").asText()).isEqualTo("折扣");
        assertThat(listed.get("discountRate").asText()).isEqualTo("0.80");
        assertThat(listed.has("changeOrderNo")).isFalse();
    }

    @Test
    void createAppliesDefaults() throws Exception {
        String token = operatorToken();
        long merchantId = newMerchant(token, "默认值景区");
        long id = data(post("/api/v1/admin/benefits", benefit(merchantId, 1, 1, "18.00"), token)).get("id").asLong();

        BenefitBrief saved = merchantSpi.findBenefit(merchantId, 1).orElseThrow();
        assertThat(saved.id()).isEqualTo(id);
        assertThat(saved.limitPerDay()).isEqualTo(1);
        assertThat(saved.limitPerYear()).isZero();
        assertThat(saved.excludeDates()).isEmpty();
        assertThat(saved.status()).isEqualTo(1);
        assertThat(saved.discountRate()).isNull();
    }

    @Test
    void createRejectsDuplicatesAndInvalidInput() throws Exception {
        String token = operatorToken();
        int before = benefitMapper.selectCount(null).intValue();

        JsonNode dup = post("/api/v1/admin/benefits", benefit(1, 1, 1, "25.00"), token);
        assertCode(dup, ErrorCode.PARAM);
        assertThat(msg(dup)).isEqualTo("该商户 × 产品已存在权益配置");

        long merchantId = newMerchant(token, "校验景区");
        Map<String, Object> noRate = benefit(merchantId, 1, 2, "25.00");
        JsonNode rate = post("/api/v1/admin/benefits", noRate, token);
        assertCode(rate, ErrorCode.PARAM);
        assertThat(msg(rate)).contains("折扣率");

        Map<String, Object> badRate = benefit(merchantId, 1, 2, "25.00");
        badRate.put("discountRate", "1.5");
        assertCode(post("/api/v1/admin/benefits", badRate, token), ErrorCode.PARAM);

        Map<String, Object> badDate = benefit(merchantId, 1, 1, "25.00");
        badDate.put("excludeDates", List.of("2026-01-01"));
        JsonNode date = post("/api/v1/admin/benefits", badDate, token);
        assertCode(date, ErrorCode.PARAM);
        assertThat(msg(date)).contains("MM-dd");

        Map<String, Object> noSuchDate = benefit(merchantId, 1, 1, "25.00");
        noSuchDate.put("excludeDates", List.of("13-01"));
        assertCode(post("/api/v1/admin/benefits", noSuchDate, token), ErrorCode.PARAM);

        Map<String, Object> noProduct = benefit(merchantId, 999, 1, "25.00");
        JsonNode product = post("/api/v1/admin/benefits", noProduct, token);
        assertCode(product, ErrorCode.PARAM);
        assertThat(msg(product)).isEqualTo("卡产品不存在");

        Map<String, Object> noMerchant = benefit(999, 1, 1, "25.00");
        JsonNode merchant = post("/api/v1/admin/benefits", noMerchant, token);
        assertCode(merchant, ErrorCode.PARAM);
        assertThat(msg(merchant)).isEqualTo("景区不存在");

        Map<String, Object> noPrice = benefit(merchantId, 1, 1, null);
        JsonNode price = post("/api/v1/admin/benefits", noPrice, token);
        assertCode(price, ErrorCode.PARAM);
        assertThat(msg(price)).isEqualTo("结算单价不能为空");

        Map<String, Object> negative = benefit(merchantId, 1, 1, "-1.00");
        assertThat(msg(post("/api/v1/admin/benefits", negative, token))).contains("结算单价");

        Map<String, Object> badType = benefit(merchantId, 1, 9, "25.00");
        assertThat(msg(post("/api/v1/admin/benefits", badType, token))).contains("权益类型");

        Map<String, Object> badRange = benefit(merchantId, 1, 1, "25.00");
        badRange.put("validFrom", "2026-12-31");
        badRange.put("validTo", "2026-01-01");
        assertThat(msg(post("/api/v1/admin/benefits", badRange, token))).contains("有效期");

        Map<String, Object> badLimit = benefit(merchantId, 1, 1, "25.00");
        badLimit.put("limitPerDay", 0);
        assertThat(msg(post("/api/v1/admin/benefits", badLimit, token))).contains("每日限次");

        Map<String, Object> badStatus = benefit(merchantId, 1, 1, "25.00");
        badStatus.put("status", 3);
        assertThat(msg(post("/api/v1/admin/benefits", badStatus, token))).contains("状态");

        Map<String, Object> missing = new LinkedHashMap<>();
        missing.put("productId", 1);
        missing.put("benefitType", 1);
        missing.put("settlePrice", "25.00");
        JsonNode required = post("/api/v1/admin/benefits", missing, token);
        assertCode(required, ErrorCode.PARAM);
        assertThat(msg(required)).contains("merchantId");

        assertThat(benefitMapper.selectCount(null).intValue()).isEqualTo(before);
    }

    @Test
    void editWithoutPriceChangeNeedsNoChangeOrder() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = edit(1);
        body.put("limitPerDay", 3);
        body.put("benefitDesc", "每天 3 次");
        body.put("limitPerYear", 12);

        assertThat(data(post("/api/v1/admin/benefits", body, token)).get("id").asLong()).isEqualTo(1L);

        BenefitBrief saved = merchantSpi.findBenefit(1L, 1L).orElseThrow();
        assertThat(saved.limitPerDay()).isEqualTo(3);
        assertThat(saved.limitPerYear()).isEqualTo(12);
        assertThat(saved.benefitDesc()).isEqualTo("每天 3 次");
        assertThat(saved.settlePrice().compareTo(new BigDecimal("25.00"))).isZero();
        assertThat(saved.excludeDates()).containsExactly("10-01~10-07");
        assertThat(jdbc.queryForObject("SELECT change_order_no FROM t_benefit WHERE id = 1", String.class)).isNull();
        assertThat(VerifyFixtures.auditCount(jdbc, "benefit_update", 1)).isEqualTo(1);
    }

    @Test
    void editCanReplaceExcludeDates() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = edit(1);
        body.put("excludeDates", List.of("10-01~10-07", "02-14~02-20"));
        assertThat(code(post("/api/v1/admin/benefits", body, token))).isZero();
        assertThat(merchantSpi.findBenefit(1L, 1L).orElseThrow().excludeDates())
                .containsExactly("10-01~10-07", "02-14~02-20");

        Map<String, Object> clear = edit(1);
        clear.put("excludeDates", List.of());
        assertThat(code(post("/api/v1/admin/benefits", clear, token))).isZero();
        assertThat(merchantSpi.findBenefit(1L, 1L).orElseThrow().excludeDates()).isEmpty();
    }

    @Test
    void priceChangeRequiresChangeOrderAndEffectiveDate() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = edit(1);
        body.put("settlePrice", "22.00");

        JsonNode noOrder = post("/api/v1/admin/benefits", body, token);
        assertCode(noOrder, ErrorCode.PARAM);
        assertThat(msg(noOrder)).isEqualTo("修改结算单价须填写变更单号与生效日期");

        Map<String, Object> half = edit(1);
        half.put("settlePrice", "22.00");
        half.put("changeOrderNo", "BG20261201001");
        assertCode(post("/api/v1/admin/benefits", half, token), ErrorCode.PARAM);

        Map<String, Object> same = edit(1);
        same.put("settlePrice", "25.00");
        // 单价没变（compareTo 相等，哪怕标度不同）→ 不需要变更单号
        same.put("settlePrice", "25.000");
        assertThat(code(post("/api/v1/admin/benefits", same, token))).isZero();

        assertThat(benefitMapper.selectById(1L).getSettlePrice().compareTo(new BigDecimal("25.00"))).isZero();
    }

    @Test
    void priceChangeWithChangeOrderSucceeds() throws Exception {
        String token = operatorToken();
        Map<String, Object> body = edit(1);
        body.put("settlePrice", "22.00");
        body.put("changeOrderNo", "BG20261201001");
        body.put("changeEffectiveDate", "2026-12-01");

        assertThat(data(post("/api/v1/admin/benefits", body, token)).get("id").asLong()).isEqualTo(1L);

        assertThat(benefitMapper.selectById(1L).getSettlePrice().compareTo(new BigDecimal("22.00"))).isZero();
        assertThat(jdbc.queryForObject("SELECT change_order_no FROM t_benefit WHERE id = 1", String.class))
                .isEqualTo("BG20261201001");
        assertThat(jdbc.queryForObject("SELECT change_effective_date FROM t_benefit WHERE id = 1", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 12, 1));
        // 新单价立即生效：核销抄的就是它
        assertThat(merchantSpi.findBenefit(1L, 1L).orElseThrow().settlePrice().compareTo(new BigDecimal("22.00"))).isZero();
        assertThat(VerifyFixtures.auditCount(jdbc, "benefit_update", 1)).isEqualTo(1);

        JsonNode listed = data(get("/api/v1/admin/benefits?merchantId=1", token)).get(0);
        assertThat(listed.get("settlePrice").asText()).isEqualTo("22.00");
        assertThat(listed.get("changeOrderNo").asText()).isEqualTo("BG20261201001");
        assertThat(listed.get("changeEffectiveDate").asText()).isEqualTo("2026-12-01");

        // 审计 before / after 记录了单价变化
        String before = jdbc.queryForObject(
                "SELECT before_json FROM t_audit_log WHERE action = 'benefit_update' AND target_id = '1'", String.class);
        String after = jdbc.queryForObject(
                "SELECT after_json FROM t_audit_log WHERE action = 'benefit_update' AND target_id = '1'", String.class);
        assertThat(before).contains("25.00");
        assertThat(after).contains("22.00").doesNotContain("25.00");
    }

    @Test
    void editCanSwitchTypeAndClearDiscountRate() throws Exception {
        String token = operatorToken();
        // 种子数据：景区 6 是折扣权益但折扣率为空
        Map<String, Object> toTicket = edit(6, 6);
        toTicket.put("benefitType", 1);
        toTicket.put("settlePrice", "20.00");
        toTicket.put("changeOrderNo", "BG001");
        toTicket.put("changeEffectiveDate", "2026-12-01");
        assertThat(data(post("/api/v1/admin/benefits", toTicket, token)).get("id").asLong()).isEqualTo(6L);
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().benefitType()).isEqualTo(1);
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().settlePrice().compareTo(new BigDecimal("20.00"))).isZero();

        // 改成折扣但未填折扣率，库里也没有 → 1001
        Map<String, Object> toDiscount = edit(6, 6);
        toDiscount.put("benefitType", 2);
        JsonNode res = post("/api/v1/admin/benefits", toDiscount, token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).contains("折扣率");

        toDiscount.put("discountRate", "0.75");
        assertThat(code(post("/api/v1/admin/benefits", toDiscount, token))).isZero();
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().discountRate().compareTo(new BigDecimal("0.75"))).isZero();
        // 单价没变 → 不需要变更单号，也没报错

        // 再改回免票：折扣率清空
        Map<String, Object> back = edit(6, 6);
        back.put("benefitType", 1);
        assertThat(code(post("/api/v1/admin/benefits", back, token))).isZero();
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().benefitType()).isEqualTo(1);
        assertThat(merchantSpi.findBenefit(6L, 1L).orElseThrow().discountRate()).isNull();
    }

    @Test
    void editRejectsDuplicatePairAndMissingBenefit() throws Exception {
        String token = operatorToken();
        Map<String, Object> move = edit(3);
        move.put("merchantId", 1);
        move.put("productId", 1);
        JsonNode dup = post("/api/v1/admin/benefits", move, token);
        assertCode(dup, ErrorCode.PARAM);
        assertThat(msg(dup)).isEqualTo("该商户 × 产品已存在权益配置");

        JsonNode res = post("/api/v1/admin/benefits", edit(999), token);
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("权益配置不存在");
    }
}
