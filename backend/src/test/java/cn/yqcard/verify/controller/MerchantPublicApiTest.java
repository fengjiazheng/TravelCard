package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.verify.VerifyTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 持卡人端景区接口 #17 列表、#18 详情（公开，无需登录；不泄露结算单价）。 */
class MerchantPublicApiTest extends VerifyTestBase {

    private static List<Long> ids(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.get("id").asLong()));
        return ids;
    }

    @Test
    void listReturnsEnabledMerchantsInSortOrderWithoutToken() throws Exception {
        JsonNode data = data(get("/api/v1/merchants", null));
        assertThat(data.get("list").size()).isEqualTo(6);
        assertThat(ids(data.get("list"))).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);

        JsonNode first = data.get("list").get(0);
        assertThat(first.get("id").asLong()).isEqualTo(1L);
        assertThat(first.get("name").asText()).isEqualTo("娘子关景区");
        assertThat(first.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(first.get("tier").asText()).isEqualTo("A");
        assertThat(first.get("regionName").asText()).isEqualTo("平定县");
        assertThat(first.get("benefitType").asInt()).isEqualTo(1);
        // 种子数据没有填权益说明：null 字段不输出
        assertThat(first.has("benefitDesc")).isFalse();
        // 商务条款不对外
        assertThat(data.toString()).doesNotContain("settlePrice").doesNotContain("25.00");
    }

    @Test
    void keywordFiltersByMerchantName() throws Exception {
        JsonNode data = data(get("/api/v1/merchants?keyword=藏山", null));
        assertThat(ids(data.get("list"))).containsExactly(2L);

        data = data(get("/api/v1/merchants?keyword=景区", null));
        assertThat(ids(data.get("list"))).containsExactly(1L, 2L, 3L);
    }

    @Test
    void regionFiltersExactly() throws Exception {
        assertThat(ids(data(get("/api/v1/merchants?region=平定县", null)).get("list")))
                .containsExactly(1L, 3L, 4L);
        assertThat(ids(data(get("/api/v1/merchants?region=盂县", null)).get("list"))).containsExactly(2L, 6L);
        assertThat(data(get("/api/v1/merchants?region=不存在", null)).get("list").size()).isZero();
    }

    @Test
    void topLimitsResultAndMustBePositive() throws Exception {
        JsonNode data = data(get("/api/v1/merchants?top=2", null));
        assertThat(data.get("list").size()).isEqualTo(2);
        assertThat(ids(data.get("list"))).containsExactly(1L, 2L);

        JsonNode bad = get("/api/v1/merchants?top=0", null);
        assertCode(bad, ErrorCode.PARAM);
        assertThat(msg(bad)).contains("top");
    }

    @Test
    void regionsCountEnabledMerchantsAndIgnoreFilters() throws Exception {
        JsonNode data = data(get("/api/v1/merchants", null));
        JsonNode regions = data.get("regions");
        assertThat(regions.size()).isEqualTo(3);
        assertThat(regions.get(0).get("name").asText()).isEqualTo("平定县");
        assertThat(regions.get(0).get("count").asLong()).isEqualTo(3L);
        assertThat(regions.get(1).get("name").asText()).isEqualTo("盂县");
        assertThat(regions.get(1).get("count").asLong()).isEqualTo(2L);
        assertThat(regions.get(2).get("name").asText()).isEqualTo("郊区");
        assertThat(regions.get(2).get("count").asLong()).isEqualTo(1L);

        // keyword / region 筛选不影响 regions
        data = data(get("/api/v1/merchants?keyword=藏山&region=盂县", null));
        assertThat(data.get("list").size()).isEqualTo(1);
        assertThat(data.get("regions")).isEqualTo(regions);
    }

    @Test
    void disabledMerchantIsHiddenEverywhere() throws Exception {
        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 1");

        JsonNode data = data(get("/api/v1/merchants", null));
        assertThat(ids(data.get("list"))).containsExactly(2L, 3L, 4L, 5L, 6L);
        JsonNode pingding = null;
        for (JsonNode r : data.get("regions")) {
            if ("平定县".equals(r.get("name").asText())) {
                pingding = r;
            }
        }
        assertThat(pingding).isNotNull();
        assertThat(pingding.get("count").asLong()).isEqualTo(2L);

        // 停用景区的权益即使启用也不展示
        JsonNode detail = get("/api/v1/merchants/1", null);
        assertCode(detail, ErrorCode.PARAM);
        assertThat(msg(detail)).isEqualTo("该景区暂未开放权益");
    }

    @Test
    void keywordWithoutMatchGivesEmptyListButRegions() throws Exception {
        JsonNode data = data(get("/api/v1/merchants?keyword=没有这个景区", null));
        assertThat(data.get("list").size()).isZero();
        assertThat(data.get("regions").size()).isEqualTo(3);
    }

    @Test
    void detailReturnsFieldsAndBenefit() throws Exception {
        jdbc.update("UPDATE t_merchant SET intro = '娘子关简介', open_time = '08:00-18:00', address = '平定县娘子关镇',"
                + " phone = '0353-1234567', lng = 113.85, lat = 37.95, cover_imgs = '/files/a.jpg,/files/b.jpg'"
                + " WHERE id = 1");

        JsonNode data = data(get("/api/v1/merchants/1", null));
        assertThat(data.get("id").asLong()).isEqualTo(1L);
        assertThat(data.get("name").asText()).isEqualTo("娘子关景区");
        assertThat(data.get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(data.get("tier").asText()).isEqualTo("A");
        assertThat(data.get("regionName").asText()).isEqualTo("平定县");
        assertThat(data.get("intro").asText()).isEqualTo("娘子关简介");
        assertThat(data.get("coverImgs").asText()).isEqualTo("/files/a.jpg,/files/b.jpg");
        assertThat(data.get("coverImgList").size()).isEqualTo(2);
        assertThat(data.get("coverImgList").get(0).asText()).isEqualTo("/files/a.jpg");
        assertThat(data.get("coverImgList").get(1).asText()).isEqualTo("/files/b.jpg");
        assertThat(data.get("openTime").asText()).isEqualTo("08:00-18:00");
        assertThat(data.get("address").asText()).isEqualTo("平定县娘子关镇");
        assertThat(data.get("phone").asText()).isEqualTo("0353-1234567");
        assertThat(data.get("lng").asDouble()).isEqualTo(113.85);
        assertThat(data.get("lat").asDouble()).isEqualTo(37.95);

        JsonNode benefit = data.get("benefit");
        assertThat(benefit.get("benefitType").asInt()).isEqualTo(1);
        assertThat(benefit.get("benefitTypeName").asText()).isEqualTo("免首道门票");
        assertThat(benefit.get("limitPerDay").asInt()).isEqualTo(1);
        assertThat(benefit.get("limitPerYear").asInt()).isZero();
        assertThat(benefit.get("excludeDates").size()).isEqualTo(1);
        assertThat(benefit.get("excludeDates").get(0).asText()).isEqualTo("10-01~10-07");
        // 商务条款不对外：任何字段都不含结算单价
        assertThat(data.toString()).doesNotContain("settlePrice").doesNotContain("Price").doesNotContain("25.00");
    }

    @Test
    void detailOfMerchantWithoutEnabledBenefitOmitsBenefit() throws Exception {
        jdbc.update("UPDATE t_benefit SET status = 0 WHERE merchant_id = 5");
        JsonNode data = data(get("/api/v1/merchants/5", null));
        assertThat(data.get("id").asLong()).isEqualTo(5L);
        assertThat(data.has("benefit")).isFalse();
        // 列表里同样不再带权益字段
        JsonNode list = data(get("/api/v1/merchants?keyword=翠枫山", null)).get("list").get(0);
        assertThat(list.has("benefitType")).isFalse();
        assertThat(list.has("benefitDesc")).isFalse();
    }

    @Test
    void detailOfDiscountMerchantShowsDiscountType() throws Exception {
        JsonNode benefit = data(get("/api/v1/merchants/6", null)).get("benefit");
        assertThat(benefit.get("benefitType").asInt()).isEqualTo(2);
        assertThat(benefit.get("benefitTypeName").asText()).isEqualTo("折扣");
        assertThat(benefit.get("excludeDates").size()).isZero();
    }

    @Test
    void detailRejectsDisabledAndMissingMerchant() throws Exception {
        jdbc.update("UPDATE t_merchant SET status = 0 WHERE id = 6");
        JsonNode disabled = get("/api/v1/merchants/6", null);
        assertCode(disabled, ErrorCode.PARAM);
        assertThat(msg(disabled)).isEqualTo("该景区暂未开放权益");

        JsonNode missing = get("/api/v1/merchants/999", null);
        assertCode(missing, ErrorCode.PARAM);
        assertThat(msg(missing)).isEqualTo("景区不存在");
    }

    @Test
    void seedMerchantHasEmptyImageListAndNoOptionalFields() throws Exception {
        JsonNode data = data(get("/api/v1/merchants/2", null));
        assertThat(data.get("coverImgList").isArray()).isTrue();
        assertThat(data.get("coverImgList").size()).isZero();
        assertThat(data.has("intro")).isFalse();
        assertThat(data.has("lng")).isFalse();
    }
}
