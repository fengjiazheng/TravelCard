package cn.yqcard.verify.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 商户与权益的入参（文档 7.2.4 #69 / #70 / #72）。 */
public final class MerchantDtos {
    private MerchantDtos() {
    }

    /**
     * 新增 / 编辑商户。新增时 merchantName 必填（Service 校验）；编辑时 null = 不改。
     * merchantType 默认 1、tier 默认 B、sort 默认 0、status 默认 1。
     */
    public record MerchantDto(
            @Size(max = 64, message = "不能超过 64 字") String merchantName,
            Integer merchantType,
            String tier,
            @Size(max = 32, message = "不能超过 32 字") String regionName,
            @Size(max = 255, message = "不能超过 255 字") String address,
            BigDecimal lng,
            BigDecimal lat,
            @Size(max = 64, message = "不能超过 64 字") String openTime,
            @Size(max = 20, message = "不能超过 20 字") String phone,
            @Size(max = 1024, message = "不能超过 1024 字") String coverImgs,
            String intro,
            Integer sort,
            Integer status) {
    }

    /**
     * 新增 / 编辑权益。id 非空为编辑；merchantId / productId / benefitType 必填；
     * benefitType=2 时 discountRate 必填；settlePrice 新增时必填；
     * 修改 settlePrice 时必须带 changeOrderNo 与 changeEffectiveDate。
     */
    public record BenefitDto(
            Long id,
            @NotNull(message = "不能为空") Long merchantId,
            @NotNull(message = "不能为空") Long productId,
            @NotNull(message = "不能为空") Integer benefitType,
            BigDecimal discountRate,
            Integer limitPerDay,
            Integer limitPerYear,
            List<String> excludeDates,
            BigDecimal settlePrice,
            LocalDate validFrom,
            LocalDate validTo,
            @Size(max = 255, message = "不能超过 255 字") String benefitDesc,
            Integer status,
            @Size(max = 32, message = "不能超过 32 字") String changeOrderNo,
            LocalDate changeEffectiveDate) {
    }
}
