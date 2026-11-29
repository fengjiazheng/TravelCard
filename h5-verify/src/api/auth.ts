import { post } from './http'

/**
 * 核销端账号（文档 7.2.2 #23 / #24）。
 * 登录态相关 key（TOKEN_KEY / MUST_CHANGE_PWD_KEY / VERIFY_INFO_KEY）在 http.ts 里定义。
 */

/** #23 POST /verify/login 的返回 */
export interface VerifyLoginResult {
  token: string
  expiresIn?: number
  merchantId?: number
  merchantName?: string
  /** 1 检票员 ｜ 2 景区管理员 */
  role?: number
  realName?: string
  /** true：首次登录，强制进入 V1a 改密 */
  mustChangePwd?: boolean
}

/** #23 POST /verify/login；2005（账号或密码错误 / 已锁定）、2002（已停用） */
export function login(account: string, password: string): Promise<VerifyLoginResult> {
  return post<VerifyLoginResult>('/verify/login', { account, password })
}

/** #24 POST /verify/password；成功后旧 token 立即失效，需重新登录；1001（规则不满足或与初始密码相同） */
export function changePassword(newPassword: string): Promise<unknown> {
  return post<unknown>('/verify/password', { newPassword })
}
