package cn.yqcard.verify.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 核销核心的出参：动态码（#14）、查卡（#25 / #26）、提交核销（#27）。都不含任何金额字段。 */
public final class VerifyCoreVos {
    private VerifyCoreVos() {
    }

    /** #14 获取动态码。expireAt 为该码失效的 unix 秒。 */
    public record DynamicCodeVo(String cardNo, String dynamicCode, long expireAt, String holderMask, String holderName,
                                String cardNoTail, LocalDate expireDate, int status, String statusName) {
    }

    /** 查卡结果里的本景区权益。 */
    public record BenefitLookupVo(String text, int benefitType, String benefitTypeName, int limitPerDay,
                                  int limitPerYear, String benefitDesc) {
    }

    /**
     * #25 / #26 查卡结果。holderName 与 holderMask 相同（兼容文档 7.3.2 的字段名）；
     * remainThisYear 为 null 表示本年不限次；checkType 为 scan / manual。
     */
    public record VerifyCardLookupVo(String holderMask, String holderName, String cardNoTail, int status,
                                     String statusName, LocalDate expireDate, BenefitLookupVo benefit,
                                     boolean verifiedToday, LocalDateTime lastVerifyTime, Integer remainThisYear,
                                     String checkType) {
    }

    /** #27 提交核销结果。verifyCount 为该卡累计核销次数。 */
    public record VerifyResult(long recordId, String holderMask, String holderName, String cardNoTail,
                               String merchantName, LocalDateTime verifyTime, int verifyCount, int verifyType,
                               int status) {
    }
}
