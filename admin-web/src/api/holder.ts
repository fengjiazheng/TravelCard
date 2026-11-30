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

/* ---------- 第五轮 A：异常实名（撤回授权 / 删除申请） ---------- */

/** A1：异常实名列表项。kind 1 撤回授权 ｜ 2 删除申请；只给脱敏字段，不给完整姓名 / 证件号 / 手机号 */
export interface AbnormalHolderRow {
  holderId: number
  realNameMask?: string
  idCardMask?: string
  mobileMask?: string
  /** 1 撤回授权 ｜ 2 删除申请 */
  kind?: number
  kindName?: string
  /** 是否同时撤回了授权 */
  revoked?: boolean
  holderType?: number
  holderTypeName?: string
  changeTime?: string
  cards?: Array<{ cardId?: number; cardNoTail?: string; status?: number; statusName?: string }>
}

/** A1 GET /admin/holders/abnormal：kind 可选（1 只看撤回授权，2 只看删除申请），按 update_time 倒序 */
export function fetchAbnormalHolders(params: { kind?: number | ''; pageNo: number; pageSize: number }): Promise<PageResult<AbnormalHolderRow>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.kind !== '' && params.kind !== undefined && params.kind !== null) q.kind = params.kind
  return get<PageResult<AbnormalHolderRow>>('/admin/holders/abnormal', q)
}

/** A2 POST /admin/holders/{holderId}/delete-complete：办结删除（实名信息匿名化）；1001 没有待处理的删除申请 */
export function completeHolderDeletion(holderId: number, body: { remark?: string } = {}): Promise<{ ok?: boolean; holderId?: number }> {
  return post<{ ok?: boolean; holderId?: number }>(`/admin/holders/${holderId}/delete-complete`, body)
}
