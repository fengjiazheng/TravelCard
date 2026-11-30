import { ApiError, get, unwrapEnvelope, type ApiEnvelope } from './http'
import { readBlobText, saveBlob } from '../utils/download'

/** 兑换码与对账单导出（文档 7.2.3 #47~#49） */

export interface RedeemCode {
  id?: number
  codeMask: string
  /** 0 未使用 ｜ 1 已使用 ｜ 2 已作废 */
  status: number
  statusName?: string
  usedDate?: string | null
  invalidReason?: string | null
}

export interface CodesQuery {
  status?: number | ''
  keyword?: string
  pageNo: number
  pageSize: number
}

/** #47 GET /channel/orders/{id}/codes */
export function fetchCodes(id: number | string, params: CodesQuery): Promise<{ list: RedeemCode[]; total: number }> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.status !== '' && params.status !== undefined && params.status !== null) q.status = params.status
  if (params.keyword) q.keyword = params.keyword
  return get<{ list: RedeemCode[]; total: number }>(`/channel/orders/${id}/codes`, q)
}

/** 导出接口返回 xlsx 文件流且需要 Authorization 头：先拿 Blob 再 <a download>（不要用 window.open） */
async function download(url: string, filename: string): Promise<void> {
  const blob = await get<Blob>(url, undefined, { responseType: 'blob' })
  if (blob && blob.type && /json/i.test(blob.type)) {
    const body = JSON.parse(await readBlobText(blob)) as ApiEnvelope<unknown>
    unwrapEnvelope<unknown>(body)
    throw new ApiError(1001, '导出失败')
  }
  saveBlob(blob, filename)
}

/** #48 GET /channel/orders/{id}/codes/export；1001（未付款确认） */
export function exportCodes(id: number | string, filename: string): Promise<void> {
  return download(`/channel/orders/${id}/codes/export`, filename)
}

/** #49 GET /channel/orders/{id}/statement/export（对账单，文件由后端生成） */
export function exportStatement(id: number | string, filename: string): Promise<void> {
  return download(`/channel/orders/${id}/statement/export`, filename)
}
