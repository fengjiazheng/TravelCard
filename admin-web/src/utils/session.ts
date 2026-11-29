import { ADMIN_NAME_KEY, ADMIN_ROLE_KEY, type AdminRole } from './roles'

/**
 * 后台登录态（localStorage）：
 * - yq.admin.token      token（与 router 的 TOKEN_KEY、http.ts 的 TOKEN_KEY 同名）
 * - yq.admin.roleCode   角色码
 * - yq.admin.name       姓名
 */
export const ADMIN_TOKEN_KEY = 'yq.admin.token'

export interface AdminSession {
  token: string
  roleCode: AdminRole | string
  name?: string
}

function isAdminRole(value: string | null): value is AdminRole {
  return value === 'SUPER_ADMIN' || value === 'OPERATOR' || value === 'FINANCE'
}

export function saveAdminSession(session: AdminSession): void {
  localStorage.setItem(ADMIN_TOKEN_KEY, session.token)
  localStorage.setItem(ADMIN_ROLE_KEY, session.roleCode)
  if (session.name) localStorage.setItem(ADMIN_NAME_KEY, session.name)
  else localStorage.removeItem(ADMIN_NAME_KEY)
}

export function clearAdminSession(): void {
  localStorage.removeItem(ADMIN_TOKEN_KEY)
  localStorage.removeItem(ADMIN_ROLE_KEY)
  localStorage.removeItem(ADMIN_NAME_KEY)
}

export function hasAdminToken(): boolean {
  return !!localStorage.getItem(ADMIN_TOKEN_KEY)
}

export function currentAdminRole(): AdminRole | null {
  const v = localStorage.getItem(ADMIN_ROLE_KEY)
  return isAdminRole(v) ? v : null
}

export function currentAdminName(): string {
  return localStorage.getItem(ADMIN_NAME_KEY) ?? ''
}
