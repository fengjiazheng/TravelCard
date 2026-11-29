package cn.yqcard.channel.redeem.vo;

import java.time.LocalDate;

/** 兑换成功后返回的卡（接口 #19）：待实名卡，到期日 / 实名截止由卡模块决定。 */
public record RedeemCardVo(long cardId, String cardNo, int status, LocalDate startDate, LocalDate expireDate,
                           LocalDate realnameDeadline) {
}
