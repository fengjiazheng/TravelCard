package cn.yqcard.platform.adminuser;

/**
 * #97 新增 / 编辑后台账号。id 有值为编辑。
 *
 * @param password 新增时的初始密码（可空：为空则随机生成并仅此一次返回）
 */
public record AdminUserSaveRequest(Long id, String name, String account, String roleCode, Integer status,
                                   String password) {
}
