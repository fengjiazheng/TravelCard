package cn.yqcard.channel.redeem.vo;

import java.time.LocalDateTime;

/** 后台兑换码列表项（接口 #91）：只有掩码，完整码只在导出文件里。 */
public record AdminRedeemCodeVo(long id, String codeMask, int status, Long cardId, LocalDateTime usedTime,
                                String invalidReason) {
}
