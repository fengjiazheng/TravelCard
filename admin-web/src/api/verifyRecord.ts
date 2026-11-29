import { get, post, type PageResult } from './http'

/** #76~#78 核销记录 / 逐笔复核 / 后台补录 */

export interface VerifyRecordQuery {
  pageNo: number
  pageSize: number
  merchantId?: number | ''
  cardNoTail?: string
  verifyType?: number | ''
  status?: number | ''
  settleExclude?: number | ''
  accountId?: number | ''
  statementId?: number | ''
  startTime?: string
  endTime?: string
}

export interface VerifyRecordRow {
  recordId: number
  verifyTime: string
  cardNoTail: string
  holderMask?: string
  merchantId?: number
  merchantName: string
  /** 1 扫码 ｜ 2 手输卡号 ｜ 3 后台补录 */
  verifyType?: number
  verifyTypeName?: string
  /** 核销时的单价快照 */
  settlePrice?: string
  /** 0 计费 ｜ 1 不计费 */
  settleExclude?: number
  /** 1 有效 ｜ 2 已撤销 */
  status?: number
  statusName?: string
  accountId?: number
  operatorName?: string
  statementId?: number | null
  reviewReason?: string
  cancelReason?: string
}

export function fetchVerifyRecords(params: VerifyRecordQuery): Promise<PageResult<VerifyRecordRow>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  for (const k of ['merchantId', 'cardNoTail', 'verifyType', 'status', 'settleExclude', 'accountId', 'statementId', 'startTime', 'endTime'] as const) {
    const v = params[k]
    if (v !== '' && v !== undefined && v !== null) q[k] = v
  }
  return get<PageResult<VerifyRecordRow>>('/admin/verify-records', q)
}

/** #77 逐笔复核：settleExclude 1 不计费（reason 必填）/ 0 恢复计费；statementId 关联结算单 */
export function reviewVerifyRecord(id: number, body: { settleExclude: 0 | 1; reason?: string; statementId?: number | null }): Promise<unknown> {
  return post<unknown>(`/admin/verify-records/${id}/review`, body)
}

export interface SupplementBody {
  cardNo: string
  merchantId: number
  /** 实际核销时间：不晚于昨天、不早于 30 天前 */
  verifyTime: string
  reason: string
  requestId: string
}

/** #78 后台补录：返回 recordId、settleMonth（归属月份）；错误码同 #27 */
export function supplementVerifyRecord(body: SupplementBody): Promise<{ recordId?: number; settleMonth?: string }> {
  return post<{ recordId?: number; settleMonth?: string }>('/admin/verify-records/supplement', body)
}
