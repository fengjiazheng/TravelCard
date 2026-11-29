import { get, post, type PageResult } from './http'

/** #73~#75 核销员账号（O/S）；账号统一由运营创建，一个账号只绑定一个景区 */

export interface VerifyAccount {
  id: number
  account: string
  realName: string
  merchantId: number
  merchantName?: string
  /** 1 检票员 ｜ 2 景区管理员 */
  role: number
  status?: number
  pwdChanged?: boolean
  lastLoginTime?: string | null
}

export type VerifyAccountAction = 'reset_pwd' | 'enable' | 'disable'

export function fetchVerifyAccounts(params: {
  pageNo: number
  pageSize: number
  merchantId?: number | ''
  role?: number | ''
  status?: number | ''
}): Promise<PageResult<VerifyAccount>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  for (const k of ['merchantId', 'role', 'status'] as const) {
    const v = params[k]
    if (v !== '' && v !== undefined && v !== null) q[k] = v
  }
  return get<PageResult<VerifyAccount>>('/admin/verify-accounts', q)
}

/** #74：account 4~20 位字母数字；返回 initialPassword 仅此一次；1001（账号重复） */
export function createVerifyAccount(body: { account: string; realName: string; merchantId: number; role: number }): Promise<{ id?: number; initialPassword?: string }> {
  return post<{ id?: number; initialPassword?: string }>('/admin/verify-accounts', body)
}

/** #75：reset_pwd / enable / disable；reset_pwd 时返回新的 initialPassword */
export function verifyAccountAction(id: number, action: VerifyAccountAction): Promise<{ initialPassword?: string }> {
  return post<{ initialPassword?: string }>(`/admin/verify-accounts/${id}/action`, { action })
}
