package cn.yqcard.verify.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商户与权益的出参。
 *
 * <p>公开接口（持卡人端）的 {@link MerchantPublicVo} / {@link MerchantDetailVo} / {@link BenefitPublicVo}
 * **不含结算单价**（商务条款不对外）；后台的 {@link MerchantVo} / {@link BenefitVo} 可含 settlePrice。
 */
public final class MerchantVos {
    private MerchantVos() {
    }

    /** 持卡人端 #17 景区列表项。name 与 merchantName 相同（文档字段名为 name）。 */
    public record MerchantPublicVo(long id, String name, String merchantName, String tier, String regionName,
                                   Integer benefitType, String benefitDesc) {
    }

    /** 持卡人端 #17 区域筛选 chip：区域名 + 启用景区数。 */
    public record RegionVo(String name, long count) {
    }

    /** 持卡人端 #17 响应。 */
    public record MerchantListVo(List<MerchantPublicVo> list, List<RegionVo> regions) {
    }

    /** 持卡人端 #18 景区详情里的权益（不含结算单价）。 */
    public record BenefitPublicVo(int benefitType, String benefitTypeName, int limitPerDay, int limitPerYear,
                                  List<String> excludeDates, String benefitDesc) {
    }

    /** 持卡人端 #18 景区详情。coverImgList 是 coverImgs 按逗号拆开的数组。 */
    public record MerchantDetailVo(long id, String name, String merchantName, String tier, String regionName,
                                   String intro, String coverImgs, List<String> coverImgList, String openTime,
                                   String address, String phone, Double lng, Double lat, BenefitPublicVo benefit) {
    }

    /** 后台 #68 商户分页项。 */
    public record MerchantVo(long id, String merchantName, int merchantType, String merchantTypeName, String tier,
                             String regionName, String address, Double lng, Double lat, String openTime, String phone,
                             String coverImgs, String intro, int sort, int status, LocalDateTime createTime,
                             LocalDateTime updateTime) {
    }

    /** 后台 #71 权益列表项（含结算单价，仅后台可见）。 */
    public record BenefitVo(long id, long merchantId, String merchantName, long productId, int benefitType,
                            String benefitTypeName, BigDecimal discountRate, int limitPerDay, int limitPerYear,
                            List<String> excludeDates, BigDecimal settlePrice, LocalDate validFrom, LocalDate validTo,
                            String benefitDesc, int status, String changeOrderNo, LocalDate changeEffectiveDate) {
    }
}
