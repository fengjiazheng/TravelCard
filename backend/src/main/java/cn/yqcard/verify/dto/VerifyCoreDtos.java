package cn.yqcard.verify.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/** 核销核心的入参（文档 7.2.2 #27、7.2.4 #78）。 */
public final class VerifyCoreDtos {
    private VerifyCoreDtos() {
    }

    /**
     * #27 提交核销。verifyType：1 扫码（dynamicCode 必填）/ 2 手输；3 后台补录请走补录接口。
     * requestId 为客户端 UUID（幂等键）。
     */
    public record VerifySubmitDto(
            @NotBlank(message = "不能为空") String cardNo,
            String dynamicCode,
            @NotBlank(message = "不能为空") @Size(max = 64, message = "不能超过 64 字") String requestId,
            @NotNull(message = "不能为空") Integer verifyType) {
    }

    /**
     * #78 后台补录。verifyTime 为实际核销时间（不晚于昨天、不早于 verify.supplement_max_days 天前），
     * 接受 yyyy-MM-dd HH:mm:ss 与 ISO 两种格式；reason 必填（≤100）。
     */
    public record SupplementDto(
            @NotBlank(message = "不能为空") String cardNo,
            @NotNull(message = "不能为空") Long merchantId,
            @NotNull(message = "不能为空") LocalDateTime verifyTime,
            @NotBlank(message = "不能为空") @Size(max = 100, message = "不能超过 100 字") String reason,
            @NotBlank(message = "不能为空") @Size(max = 64, message = "不能超过 64 字") String requestId) {
    }
}
