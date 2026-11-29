/**
 * 后台角色（文档 1.5 / 3.7）：SUPER_ADMIN 超级管理员 ｜ OPERATOR 运营专员 ｜ FINANCE 财务。
 * 角色码由登录页写入 localStorage['yq.admin.roleCode']，路由守卫、canAccess、AdminLayout 都读这一个 key。
 */

export type AdminRole = 'SUPER_ADMIN' | 'OPERATOR' | 'FINANCE'

export const ADMIN_ROLE_KEY = 'yq.admin.roleCode'
export const ADMIN_NAME_KEY = 'yq.admin.name'

export const ADMIN_ROLES: AdminRole[] = ['SUPER_ADMIN', 'OPERATOR', 'FINANCE']

function isAdminRole(value: string | null): value is AdminRole {
  return value === 'SUPER_ADMIN' || value === 'OPERATOR' || value === 'FINANCE'
}

/** 当前登录角色；未登录或角色码非法 → null。 */
export function currentRole(): AdminRole | null {
  if (typeof localStorage === 'undefined') return null
  const value = localStorage.getItem(ADMIN_ROLE_KEY)
  return isAdminRole(value) ? value : null
}

/** 角色判断：SUPER_ADMIN 恒通过；无角色 → false。 */
export function hasRole(...allowed: AdminRole[]): boolean {
  const role = currentRole()
  if (!role) return false
  if (role === 'SUPER_ADMIN') return true
  return allowed.includes(role)
}
