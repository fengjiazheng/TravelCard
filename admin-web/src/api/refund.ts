import { get, post, type PageResult } from './http'

/** #60~#63 退款审核（O/F/S，见文档 5.8.2） */

export interface RefundRow {
  id: number
  orderNo: string
  holderMask?: string
  idCardTail?: string
  refundType?: number
  refundStatus?: number
  refundStatusName?: string
  refundAmount?: string
  applyTime?: string
  reason?: string
  acceptRemark?: string
  rejectReason?: string
}

export function fetchRefunds(params: { refundStatus?: number | ''; pageNo: number; pageSize: number }): Promise<PageResult<RefundRow>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.refundStatus !== '' && params.refundStatus !== undefined && params.refundStatus !== null) q.refundStatus = params.refundStatus
  return get<PageResult<RefundRow>>('/admin/refunds', q)
}

/** #61 受理通过（O/S）：remark 必填 → refundStatus=2；7002 */
export function acceptRefund(id: number, remark: string): Promise<unknown> {
  return post<unknown>(`/admin/refunds/${id}/accept`, { remark })
}

/** #62 审核并发起退款（F/S）：成功 refundStatus=4，失败保持 3；5003、7002 */
export function approveRefund(id: number): Promise<unknown> {
  return post<unknown>(`/admin/refunds/${id}/approve`)
}

/** #63 驳回（O/F/S）：reason 必填 → refundStatus=5 */
export function rejectRefund(id: number, reason: string): Promise<unknown> {
  return post<unknown>(`/admin/refunds/${id}/reject`, { reason })
}
