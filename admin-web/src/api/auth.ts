import { get, post } from './http'
import type { AdminRole } from '../utils/roles'

/** 后台登录（脚手架补充接口）：POST /admin/auth/login、GET /admin/auth/me */

export interface AdminLoginResult {
  token: string
  expiresIn?: number
  adminId?: number
  name?: string
  account?: string
  roleCode?: AdminRole | string
}

export interface AdminProfile {
  adminId?: number
  account?: string
  name?: string
  roleCode?: AdminRole | string
}

export function login(account: string, password: string): Promise<AdminLoginResult> {
  return post<AdminLoginResult>('/admin/auth/login', { account, password })
}

export function fetchMe(): Promise<AdminProfile> {
  return get<AdminProfile>('/admin/auth/me')
}
