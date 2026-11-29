package cn.yqcard.card.vo;

import cn.yqcard.card.service.StudentVerifyService.FailedHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** card 模块 HTTP 接口出参（record）。不含证件号 / 手机号 / 姓名明文。 */
public final class CardVos {
    private CardVos() {
    }

    /** #10 实名结果。 */
    public record RealnameVo(int status, String statusName, LocalDate startDate, LocalDate expireDate,
                             boolean needStudentVerify) {
    }

    /** #11 上传学生证结果。 */
    public record StudentVerifyVo(int verifyStatus, int cardStatus) {
    }

    /** #12 卡包列表项。 */
    public record CardSummaryVo(long cardId, String cardNo, String productName, int channelType, String channelName,
                                int sourceType, int status, String statusName, String holderMask, LocalDate startDate,
                                LocalDate expireDate, int verifyCount, LocalDate realnameDeadline) {
    }

    /** #13 卡详情里的权益（按商户）。 */
    public record BenefitVo(long merchantId, String merchantName, int limitPerDay, int limitPerYear,
                            int usedThisYear) {
    }

    /** #13 卡详情。 */
    public record CardDetailVo(long cardId, String cardNo, String productName, int channelType, String channelName,
                               int sourceType, int status, String statusName, String holderMask, LocalDate startDate,
                               LocalDate expireDate, int verifyCount, LocalDate realnameDeadline, boolean needRealname,
                               boolean canRenew, boolean authSuspended, List<BenefitVo> benefits) {
    }

    /** #20 个人信息与隐私。 */
    public record HolderPrivacyVo(String realNameMask, String idCardMask, String mobileMask, Integer holderType,
                                  Integer authStatus, LocalDateTime authTime, Integer deleteStatus,
                                  LocalDateTime agreementTime) {
    }

    /** #21 撤回授权结果。 */
    public record RevokeVo(int authStatus) {
    }

    /** #22 删除申请结果。 */
    public record DeleteApplyVo(int deleteStatus) {
    }

    /** 隐私短信发码结果。 */
    public record SmsIssueVo(int expiresIn) {
    }

    /** #64 后台卡列表项（卡号只给后 4 位）。 */
    public record AdminCardVo(long cardId, String cardNoTail, int channelType, String channelName, int sourceType,
                              String holderMask, String idCardTail, String mobileTail, int status, String statusName,
                              LocalDate startDate, LocalDate expireDate, int verifyCount, int version) {
    }

    /** #64 指标卡（按不带 status 的同样筛选条件统计）。 */
    public record CardKpiVo(long active, long pendingRealname, long frozen, long refunded) {
    }

    /** #64 分页返回。 */
    public record AdminCardPageVo(List<AdminCardVo> list, CardKpiVo kpi, long total, long pageNo, long pageSize) {
    }

    /** #65 卡操作结果。 */
    public record CardActionVo(boolean ok, Integer newStatus, Long newCardId, String newCardNoTail) {
    }

    /** #66 学生证待审列表项。 */
    public record HolderVerifyVo(long holderId, String holderMask, String idCardTail, int holderType,
                                 int verifyStatus, String verifyStatusName, List<String> verifyImgUrl,
                                 LocalDateTime verifyTime, LocalDateTime submitTime, long cardId,
                                 String cardNoTail, int cardStatus) {
    }

    /** #67 批量审核结果。 */
    public record BatchVerifyVo(int success, List<FailedHolder> failed) {
    }
}
