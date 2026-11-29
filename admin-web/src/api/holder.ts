import { get, post, type PageResult } from './http'

/** #66~#67 学生证实名审核（O/S，见文档 5.4.3） */

export interface HolderVerifyRow {
  holderId: number
  holderMask: string
  idCardTail?: string
  holderType?: number
  /** 签名链接；GET 时后端写审计 */
  verifyImgUrl?: string
  verifyTime?: string
  cardId?: number
  verifyStatus?: number
  verifyStatusName?: string
  studentDeadline?: string
}

export function fetchHoldersVerify(params: { verifyStatus?: number | ''; pageNo: number; pageSize: number }): Promise<PageResult<HolderVerifyRow>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.verifyStatus !== '' && params.verifyStatus !== undefined && params.verifyStatus !== null) q.verifyStatus = params.verifyStatus
  return get<PageResult<HolderVerifyRow>>('/admin/holders/verify', q)
}

export interface BatchVerifyResult {
  success?: number
  failed?: Array<number | { holderId?: number; reason?: string }>
}

/** #67：holderIds 必填；action pass / reject；reason（驳回必填） */
export function batchVerifyHolders(body: { holderIds: number[]; action: 'pass' | 'reject'; reason?: string }): Promise<BatchVerifyResult> {
  return post<BatchVerifyResult>('/admin/holders/verify/batch', body)
}
