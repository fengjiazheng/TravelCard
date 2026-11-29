package cn.yqcard.verify.vo;

import java.time.LocalDateTime;

/** 核销员账号相关出参。任何出参都不含密码 / 哈希；初始密码只在创建 / 重置时返回一次。 */
public final class AccountVos {
    private AccountVos() {
    }

    /** #23 登录结果。mustChangePwd 为 true 时核销端强制进入改密页。 */
    public record AccountLoginVo(String token, long expiresIn, long accountId, long merchantId, String merchantName,
                                 int role, String roleName, String realName, boolean mustChangePwd) {
    }

    /** #73 核销员列表项。 */
    public record AccountVo(long id, String account, String realName, long merchantId, String merchantName, int role,
                            String roleName, int status, boolean pwdChanged, LocalDateTime lastLoginTime,
                            LocalDateTime createTime) {
    }
}
