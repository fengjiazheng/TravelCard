package cn.yqcard.channel.auth.vo;

/**
 * 登录结果（接口 #38）。
 *
 * @param expiresIn  token 有效期（秒）
 * @param contactName 经办人姓名（脱敏，如「李 *」）
 */
public record ChannelLoginVo(String token, long expiresIn, String channelName, String contactName) {
}
