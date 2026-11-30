import { get, post, type PageResult } from './http'
import type { AdminRole } from '../utils/roles'

/** #96~#97 后台账号（仅超管）；第五轮 B 补上重置密码 */

export interface AdminUserRow {
  id: number
  name: string
  account: string
  roleCode: AdminRole | string
  status?: number
  lastLoginTime?: string | null
}

export function fetchAdminUsers(params: { pageNo: number; pageSize: number }): Promise<PageResult<AdminUserRow>> {
  return get<PageResult<AdminUserRow>>('/admin/users', params)
}

/** #97：id 有则编辑；name、account、roleCode、status 必填；1001（账号重复） */
export function saveAdminUser(body: {
  id?: number
  name: string
  account: string
  roleCode: AdminRole | string
  status: number
}): Promise<unknown> {
  return post<unknown>('/admin/users', body)
}

/** 第五轮 B POST /admin/users/{id}/reset-password（仅超管）：无请求体；初始密码只返回这一次 */
export function resetAdminPassword(id: number): Promise<{ id?: number; account?: string; password?: string }> {
  return post<{ id?: number; account?: string; password?: string }>(`/admin/users/${id}/reset-password`)
}
