package cn.yqcard.channel.redeem.vo;

import cn.yqcard.common.ErrorCode;

/**
 * 兑换事务的结果：成功带卡信息；失败带错误码（6001~6004）。
 *
 * <p>事务方法不抛业务异常而是返回结果，是为了让「发现已过期 → 置为已作废」的写入随事务正常提交，
 * 再由 controller 把失败结果转成 BizException（在事务里先写再抛会让写入回滚丢失）。
 */
public record RedeemOutcome(ErrorCode error, RedeemCardVo card) {

    public static RedeemOutcome fail(ErrorCode error) {
        return new RedeemOutcome(error, null);
    }

    public static RedeemOutcome success(RedeemCardVo card) {
        return new RedeemOutcome(null, card);
    }

    public boolean ok() {
        return error == null;
    }
}
