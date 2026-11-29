import { get, post, type PageResult } from './http'
import { downloadFile } from './download'

/** #79~#84 结算管理（O/F/S，见文档 5.9） */

export interface StatementPreview {
  /** #79 的表里没有 id，#81~#84 都要用：兼容 id / statementId */
  id?: number
  statementId?: number
  merchantId: number
  merchantName: string
  verifyCount: number
  unitPrice: string
  countAmount: string
  adjustAmount: string
  capDeduction: string
  payableAmount: string
  status: number
  version?: number
  confirmDeadline?: string | null
  objectionRecordIds?: number[]
  objectionReason?: string | null
}

export interface CapMerchant {
  merchantName: string
  amount: string
}

export interface CapCard {
  cardId: number
  cardNoTail: string
  holderMask?: string
  totalCount?: number
  totalAmount?: string
  overCap?: string
  suggestDeduction: string
  byMerchant?: CapMerchant[]
}

export interface SettlePreview {
  statements?: StatementPreview[]
  capList?: CapCard[]
  capTotal?: string
}

/** #79 GET /admin/settle/preview?month= */
export function fetchSettlePreview(month: string): Promise<SettlePreview> {
  return get<SettlePreview>('/admin/settle/preview', { month })
}

/** #80 生成结算单：已存在的月份不重复生成 */
export function generateStatements(month: string, requestId: string): Promise<{ generated?: number }> {
  return post<{ generated?: number }>('/admin/settle/generate', { month, requestId })
}

export interface CapAdjustment {
  cardId: number
  amount: string
  reason?: string
}

/** #81 确认封顶核减并发出（F/S）：capDeduction ≤ 0；7002（非草稿）、7003（核减金额无效） */
export function confirmCap(
  id: number,
  body: { capDeduction: string; adjustments?: CapAdjustment[]; requestId: string },
): Promise<unknown> {
  return post<unknown>(`/admin/settle/statements/${id}/cap`, body)
}

/** #82 红字冲减重出单（O/S）：version+1、status=1、confirmDeadline；7002（非「有异议」） */
export function regenerateStatement(id: number, requestId: string): Promise<{ version?: number; status?: number; confirmDeadline?: string }> {
  return post<{ version?: number; status?: number; confirmDeadline?: string }>(`/admin/settle/statements/${id}/regenerate`, { requestId })
}

/** #83 登记付款（F/S）：payTime 必填；voucherUrl */
export function payStatement(id: number, body: { payTime: string; voucherUrl?: string }): Promise<unknown> {
  return post<unknown>(`/admin/settle/statements/${id}/pay`, body)
}

export interface SettleItem {
  recordId?: number
  id?: number
  itemType?: number
  verifyTime?: string
  cardNoTail?: string
  holderMask?: string
  operatorName?: string
  verifyType?: number
  amount?: string
  remark?: string
}

/** #84 导出 xlsx（含明细与核减行）；文件名 结算明细_{景区}_{月份}.xlsx */
export function exportStatement(id: number, filename: string): Promise<void> {
  return downloadFile(`/admin/settle/statements/${id}/export`, undefined, filename)
}

/**
 * 后台结算明细：文档没有单独接口，按 #33 的形状调 GET /admin/settle/statements/{id}/items；
 * 404（接口暂未提供）由页面捕获后显示提示。
 */
export function fetchStatementItems(
  id: number,
  params: { pageNo: number; pageSize: number; itemType?: number | '' },
): Promise<PageResult<SettleItem>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.itemType !== '' && params.itemType !== undefined && params.itemType !== null) q.itemType = params.itemType
  return get<PageResult<SettleItem>>(`/admin/settle/statements/${id}/items`, q)
}
