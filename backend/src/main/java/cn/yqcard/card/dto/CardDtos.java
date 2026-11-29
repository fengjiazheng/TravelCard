package cn.yqcard.card.dto;

import java.util.List;

/** card 模块 HTTP 接口入参（record）。含明文的入参一律覆写 toString。 */
public final class CardDtos {
    private CardDtos() {
    }

    /** #10 实名入参（明文，toString 已屏蔽）。 */
    public record RealnameReq(String realName, String idCardNo, String mobile, String smsCode,
                              Boolean authAgreed, Boolean agreementAgreed, String requestId) {
        @Override
        public String toString() {
            return "RealnameReq[***]";
        }
    }

    /** #11 学生证照片。 */
    public record StudentVerifyReq(List<String> imageUrls) {
    }

    /** #21 / #22 / 发码 的幂等键。 */
    public record RequestIdReq(String requestId) {
    }

    /** #22 删除申请：短信验证码必填。 */
    public record DeleteApplyReq(String smsCode, String requestId) {
    }

    /** #65 卡操作入参。 */
    public record CardActionReq(String action, Integer days, String reason, NewHolder newHolder, Integer version) {
    }

    /** #65 换绑的新持卡人（明文，toString 已屏蔽）。 */
    public record NewHolder(String realName, String idCardNo, String mobile) {
        @Override
        public String toString() {
            return "NewHolder[***]";
        }
    }

    /** #67 批量审核入参。 */
    public record BatchVerifyReq(List<Long> holderIds, String action, String reason) {
    }
}
