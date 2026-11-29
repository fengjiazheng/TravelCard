import { get, post, put, type PageResult } from './http'

/** #85~#92 工会管理（O/S） */

export interface Channel {
  id: number
  channelName: string
  unitType?: number
  contactName: string
  contactMobileMask?: string
  inviteCode: string
  entryUrl?: string
  status?: number
  orderCount?: number
  remark?: string
}

export function fetchChannels(params: { pageNo: number; pageSize: number; status?: number | '' }): Promise<PageResult<Channel>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.status !== '' && params.status !== undefined && params.status !== null) q.status = params.status
  return get<PageResult<Channel>>('/admin/channels', q)
}

export interface ChannelBody {
  channelName: string
  contactName: string
  contactMobile: string
  unitType?: number
  remark?: string
}

/** #86 建档：返回 id、inviteCode、entryUrl；1001（手机号已建档） */
export function createChannel(body: ChannelBody): Promise<{ id?: number; inviteCode?: string; entryUrl?: string }> {
  return post<{ id?: number; inviteCode?: string; entryUrl?: string }>('/admin/channels', body)
}

/** #87 编辑 / 启停 */
export function updateChannel(id: number, body: ChannelBody & { status?: number }): Promise<unknown> {
  return put<unknown>(`/admin/channels/${id}`, body)
}

export interface ChannelOrder {
  id: number
  orderNo: string
  channelId?: number
  channelName?: string
  source?: number
  productId?: number
  productName?: string
  cardQty: number
  unitPrice?: string
  totalAmount?: string
  payStatus?: number
  deliverMode: number
  status: number
  statusName?: string
  createTime?: string
  contractFileUrl?: string | null
  remark?: string
  generatedCount?: number
}

export interface ChannelOrderBody {
  channelId: number
  productId: number
  cardQty: number
  deliverMode: number
  contractFileUrl?: string
  remark?: string
  requestId: string
}

/** #88 代下单：返回 orderNo、unitPrice、totalAmount、status=1 */
export function createChannelOrder(body: ChannelOrderBody): Promise<{ orderNo?: string; unitPrice?: string; totalAmount?: string; status?: number; id?: number }> {
  return post<{ orderNo?: string; unitPrice?: string; totalAmount?: string; status?: number; id?: number }>('/admin/channel-orders', body)
}

/** #89 收款确认（登记收款）：status=2 执行中 */
export function payConfirmChannelOrder(id: number, body: { payTime: string; payAmount: string; voucherUrl?: string }): Promise<unknown> {
  return post<unknown>(`/admin/channel-orders/${id}/pay-confirm`, body)
}

/** #90 生成兑换码：qty 默认 = 卡量 − 已生成；redeemExpireDate 默认次年 3-31 */
export function generateCodes(id: number, body: { qty?: number; redeemExpireDate?: string; requestId: string }): Promise<{ generated?: number; batchNo?: string }> {
  return post<{ generated?: number; batchNo?: string }>(`/admin/channel-orders/${id}/codes`, body)
}

export interface RedeemCode {
  id: number
  codeMask: string
  status: number
  statusName?: string
  cardId?: number | null
  usedTime?: string | null
  invalidReason?: string | null
}

/** #91 兑换码列表（只显示掩码） */
export function fetchChannelOrderCodes(
  id: number,
  params: { status?: number | ''; keyword?: string; pageNo: number; pageSize: number },
): Promise<PageResult<RedeemCode>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  for (const k of ['status', 'keyword'] as const) {
    const v = params[k]
    if (v !== '' && v !== undefined && v !== null) q[k] = v
  }
  return get<PageResult<RedeemCode>>(`/admin/channel-orders/${id}/codes`, q)
}

export interface ImportErrorRow {
  row?: number
  reason?: string
  value?: string
}

export interface ImportResult {
  total?: number
  success?: number
  failed?: number
  errors?: ImportErrorRow[]
  errorFileUrl?: string | null
}

export const UPLOAD_TIMEOUT = 60000

/** #92 名单导入（multipart：file、orderId），超时 60 秒 */
export function importRoster(orderId: number, file: File): Promise<ImportResult> {
  const form = new FormData()
  form.append('file', file)
  form.append('orderId', String(orderId))
  return post<ImportResult>(`/admin/channel-orders/${orderId}/import`, form, { timeout: UPLOAD_TIMEOUT })
}

/**
 * 后台团购单列表：文档没有单独接口，按 #40 的形状调 GET /admin/channel-orders?channelId&pageNo&pageSize；
 * 404（接口暂未提供）由页面捕获后显示空态说明。
 */
export function fetchChannelOrders(params: { channelId?: number | ''; pageNo: number; pageSize: number }): Promise<PageResult<ChannelOrder>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.channelId !== '' && params.channelId !== undefined && params.channelId !== null) q.channelId = params.channelId
  return get<PageResult<ChannelOrder>>('/admin/channel-orders', q)
}
