import { MUST_CHANGE_PWD_KEY, TOKEN_KEY, VERIFY_INFO_KEY } from '../api/http'
import { PENDING_KEY, RESULT_KEY } from '../store/verify-flow'

/**
 * 核销端登录态（localStorage）：
 * - yq.verify.token            token
 * - yq.verify.mustChangePwd    '1' / '0'（2004 时置 '1' 并跳改密页）
 * - yq.verify.info             JSON { merchantId, merchantName, role, realName }
 */

export interface VerifyLoginInfo {
  merchantId?: number
  merchantName?: string
  /** 1 检票员 ｜ 2 景区管理员 */
  role?: number
  realName?: string
}

export const MUST_CHANGE = '1'

export function saveSession(login: {
  token: string
  mustChangePwd?: boolean
  merchantId?: number
  merchantName?: string
  role?: number
  realName?: string
}): VerifyLoginInfo {
  const info: VerifyLoginInfo = {
    merchantId: login.merchantId,
    merchantName: login.merchantName,
    role: login.role,
    realName: login.realName,
  }
  localStorage.setItem(TOKEN_KEY, login.token)
  localStorage.setItem(MUST_CHANGE_PWD_KEY, login.mustChangePwd ? MUST_CHANGE : '0')
  localStorage.setItem(VERIFY_INFO_KEY, JSON.stringify(info))
  return info
}

export function clearSession(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(MUST_CHANGE_PWD_KEY)
  localStorage.removeItem(VERIFY_INFO_KEY)
  try {
    sessionStorage.removeItem(PENDING_KEY)
    sessionStorage.removeItem(RESULT_KEY)
  } catch {
    /* ignore */
  }
}

export function hasToken(): boolean {
  return !!localStorage.getItem(TOKEN_KEY)
}

/** 读登录信息；解析失败返回空对象（页面自行兜底） */
export function loginInfo(): VerifyLoginInfo {
  try {
    const raw = localStorage.getItem(VERIFY_INFO_KEY)
    if (!raw) return {}
    const parsed = JSON.parse(raw) as VerifyLoginInfo
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}

/** 当前角色：读不到按检票员（1）处理，避免误放开景区管理员功能 */
export function verifyRole(): number {
  const role = loginInfo().role
  return typeof role === 'number' && role === 2 ? 2 : 1
}

/** 景区管理员才能看结算对账 */
export function isAdmin(): boolean {
  return verifyRole() === 2
}

export function isMustChangePwd(): boolean {
  return localStorage.getItem(MUST_CHANGE_PWD_KEY) === MUST_CHANGE
}

/** 任何接口返回 2004 时调用：置标记，路由守卫会把页面带到改密页 */
export function markMustChangePwd(): void {
  localStorage.setItem(MUST_CHANGE_PWD_KEY, MUST_CHANGE)
}
