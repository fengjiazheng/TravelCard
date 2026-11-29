package cn.yqcard.platform.sysparam;

/** #94 修改全局参数：{value, superPassword}（超管密码二次确认）。 */
public record SysParamUpdateRequest(String value, String superPassword) {
}
