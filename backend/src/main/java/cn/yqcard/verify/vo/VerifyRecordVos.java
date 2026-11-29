package cn.yqcard.verify.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 核销记录相关出参。核销端的 {@link TodayRecordVo} / {@link VerifyStatsVo} / {@link CardRecordVo}
 * 不含金额；后台的 {@link VerifyRecordAdminVo} 含单价快照 settlePrice。
 */
public final class VerifyRecordVos {
    private VerifyRecordVos() {
    }

    /** #29 当日记录项。canCancel：有效 + 本人 + 非补录 + 在撤销时限内。 */
    public record TodayRecordVo(long recordId, LocalDateTime verifyTime, String holderMask, String cardNoTail,
                                int verifyType, String verifyTypeName, int status, String statusName,
                                boolean canCancel, String operatorName, long operatorId, LocalDateTime cancelTime,
                                String cancelReason) {
    }

    /** #30 统计：今日有效、今日已撤销、本月有效（按 verify_date）。 */
    public record VerifyStatsVo(long todayCount, long todayCancelled, long monthCount) {
    }

    /** #76 后台核销记录项。只给卡号后 4 位。 */
    public record VerifyRecordAdminVo(long recordId, LocalDateTime verifyTime, String cardNoTail, String holderMask,
                                      long merchantId, String merchantName, int verifyType, String verifyTypeName,
                                      BigDecimal settlePrice, int settleExclude, String excludeReason,
                                      LocalDateTime excludeTime, int status, String statusName, long operatorId,
                                      String operatorName, Long statementId, int settleStatus,
                                      String supplementReason, LocalDateTime cancelTime, String cancelReason,
                                      String ip) {
    }

    /** #15 持卡人核销记录项。 */
    public record CardRecordVo(String merchantName, LocalDateTime verifyTime, int verifyType,
                               String verifyTypeName, int status, String statusName, LocalDateTime cancelTime) {
    }

    /** #15 汇总：有效记录数、去重景区数、本年剩余次数（null = 不限）。 */
    public record CardRecordSummaryVo(long totalCount, long merchantCount, Integer remainThisYear) {
    }

    /** #15 响应：分页 + summary。 */
    public record CardRecordPageVo(List<CardRecordVo> list, long total, long pageNo, long pageSize,
                                   CardRecordSummaryVo summary) {
    }
}
