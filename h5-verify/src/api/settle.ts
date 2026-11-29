import { ApiError, get, post, unwrapEnvelope, type ApiEnvelope } from './http'
import { readBlobText, saveBlob } from '../utils/download'

/**
 * 景区端结算对账（文档 7.2.2 #31~#36，仅景区管理员）。
 */

export interface SettleStatement {
  id: number
  settleMonth: string
  merchantId?: number
  merchantName?: string
  verifyCount?: number
  /** 结算单价（合同单价） */
  unitPrice?: string
  /** 按次金额 = 次数 × 单价 */
  countAmount?: string
  /** 红字冲减 */
  adjustAmount?: string
  /** 封顶核减（负数或 0） */
  capDeduction?: string
  payableAmount?: string
  /** 0 草稿 ｜ 1 待确认 ｜ 2 已确认 ｜ 3 已付款 ｜ 4 有异议 */
  status?: number
  statusName?: string
  confirmDeadline?: string | null
  /** 已撤销笔数（#32 单列） */
  cancelledCount?: number
  version?: number
  confirmType?: number | null
  objectionReason?: string | null
}

export interface SettleItem {
  /** 明细 / 记录 ID（提异议时作为 recordIds） */
  recordId?: number
  id?: number
  /** 1 核销明细 ｜ 2 红字冲减 ｜ 3 封顶核减 */
  itemType?: number
  verifyTime?: string
  cardNoTail?: string
  holderMask?: string
  holderName?: string
  operatorName?: string
  amount?: string
  remark?: string
  /** 若后端返回了该字段：1 不计费 */
  settleExclude?: number
}

export interface SettleItemsPage {
  list: SettleItem[]
  total: number
  pageNo?: number
  pageSize?: number
}

export interface StatementItemsQuery {
  pageNo: number
  pageSize: number
  itemType?: number | null
}

/** #31 GET /settle/statements；2002（检票员无权限） */
export function fetchStatements(): Promise<SettleStatement[]> {
  return get<SettleStatement[]>('/settle/statements')
}

/** #32 GET /settle/statements/{id}；2002（非本景区） */
export function fetchStatement(id: number | string): Promise<SettleStatement> {
  return get<SettleStatement>(`/settle/statements/${id}`)
}

/** #33 GET /settle/statements/{id}/items */
export function fetchStatementItems(id: number | string, query: StatementItemsQuery): Promise<SettleItemsPage> {
  const q: Record<string, unknown> = { pageNo: query.pageNo, pageSize: query.pageSize }
  if (query.itemType !== undefined && query.itemType !== null) q.itemType = query.itemType
  return get<SettleItemsPage>(`/settle/statements/${id}/items`, q)
}

/** #35 POST /settle/statements/{id}/confirm；7001（已过截止日或已确认）、7002（状态不允许） */
export function confirmStatement(id: number | string, requestId: string): Promise<unknown> {
  return post<unknown>(`/settle/statements/${id}/confirm`, { requestId })
}

/** #36 POST /settle/statements/{id}/objection；recordIds 至少 1 条，reason 5~200 字 */
export function objectStatement(
  id: number | string,
  params: { recordIds: number[]; reason: string; requestId: string },
): Promise<unknown> {
  return post<unknown>(`/settle/statements/${id}/objection`, params)
}

/**
 * #34 GET /settle/statements/{id}/export：xlsx 文件流，需要 Authorization 头，不能用 window.open。
 * 后端出错时会以 JSON 返回 {code,msg}，这里解析后抛出后端原始 ApiError，避免把错误 JSON 存成 xlsx。
 */
export async function exportStatement(id: number | string, filename: string): Promise<void> {
  const blob = await get<Blob>(`/settle/statements/${id}/export`, undefined, { responseType: 'blob' })
  if (blob && blob.type && /json/i.test(blob.type)) {
    const body = JSON.parse(await readBlobText(blob)) as ApiEnvelope<unknown>
    unwrapEnvelope<unknown>(body)
    throw new ApiError(1001, '导出失败')
  }
  saveBlob(blob, filename)
}
