import { get, post, put, type PageResult } from './http'

/** #68~#70 商户（本期只有景区） */

export interface Merchant {
  id: number
  merchantName: string
  merchantType?: number
  tier?: string
  regionName?: string
  address?: string
  lng?: number | string | null
  lat?: number | string | null
  openTime?: string
  phone?: string
  coverImgs?: string[] | string | null
  intro?: string
  sort?: number
  status?: number
}

export type MerchantBody = Omit<Merchant, 'id'>

export function fetchMerchants(params: { pageNo: number; pageSize: number; status?: number | '' }): Promise<PageResult<Merchant>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.status !== '' && params.status !== undefined && params.status !== null) q.status = params.status
  return get<PageResult<Merchant>>('/admin/merchants', q)
}

/** #69：返回 id；1001（名称重复） */
export function createMerchant(body: MerchantBody): Promise<{ id?: number }> {
  return post<{ id?: number }>('/admin/merchants', body)
}

/** #70 */
export function updateMerchant(id: number, body: MerchantBody): Promise<unknown> {
  return put<unknown>(`/admin/merchants/${id}`, body)
}
