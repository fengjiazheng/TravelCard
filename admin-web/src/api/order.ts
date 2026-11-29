import { get, post, type PageResult } from './http'

/** #56~#59 订单管理（O/F/S） */

export interface OrderQuery {
  pageNo: number
  pageSize: number
  orderNo?: string
  mobileTail?: string
  channelType?: number | ''
  /** 卡状态（t_card.status） */
  cardStatus?: number | ''
  payType?: string | ''
  startTime?: string
  endTime?: string
  /** 只看已支付未开卡的购卡订单（工作台待办跳转用） */
  unopened?: boolean
}

export interface OrderRow {
  orderNo: string
  createTime?: string
  channelType?: number
  channelName?: string
  qty?: number
  payAmount?: string
  payType?: string
  payTypeName?: string
  payStatus?: number
  payStatusName?: string
  /** 卡业务状态（t_card.status） */
  cardStatus?: number
  cardStatusName?: string
  bizType?: number
  productName?: string
  orderStatus?: number
  orderStatusName?: string
  /** 已支付未开卡等扩展标记（字段名以后端为准，前端容错） */
  openedCount?: number
  paid?: boolean
}

export interface OrderCard {
  cardId?: number
  cardNoTail?: string
  cardNoMask?: string
  status?: number
  statusName?: string
  startDate?: string
  expireDate?: string
}

export interface OrderRefund {
  id?: number
  refundType?: number
  refundStatus?: number
  refundAmount?: string
  applyTime?: string
  reason?: string
}

export interface OrderInvoice {
  invoiceTitle?: string
  invoiceTaxNo?: string
  invoiceType?: number
  invoiceStatus?: number
  invoiceStatusName?: string
}

export interface OrderLog {
  time?: string
  operator?: string
  action?: string
  content?: string
  [k: string]: unknown
}

export interface OrderDetail extends OrderRow {
  id?: number
  userId?: number
  mobileMask?: string
  holderMask?: string
  transactionId?: string
  payTime?: string
  remark?: string
  ext?: Record<string, unknown>
  cards?: OrderCard[]
  refund?: OrderRefund | null
  invoice?: OrderInvoice | null
  logs?: OrderLog[]
}

export function fetchOrders(params: OrderQuery): Promise<PageResult<OrderRow>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  // 布尔开关只传 true；其余空值不传
  for (const k of ['orderNo', 'mobileTail', 'channelType', 'cardStatus', 'payType', 'startTime', 'endTime', 'unopened'] as const) {
    const v = params[k]
    if (typeof v === 'boolean' ? v : v !== undefined && v !== null && v !== '') q[k] = v
  }
  return get<PageResult<OrderRow>>('/admin/orders', q)
}

/** #57：订单 + 扩展 + cards[] + refund + invoice + 操作日志 */
export function fetchOrderDetail(orderNo: string): Promise<OrderDetail> {
  return get<OrderDetail>(`/admin/orders/${orderNo}`)
}

/** #58 线下收款登记（O/S）：payTime、payAmount 必填 */
export function offlinePay(
  orderNo: string,
  body: { payTime: string; payAmount: string; voucherUrl?: string; remark?: string },
): Promise<unknown> {
  return post<unknown>(`/admin/orders/${orderNo}/offline-pay`, body)
}

/** #59 手工开卡（O/S）：幂等，重复调用返回 0 */
export function manualOpen(orderNo: string): Promise<{ cardsCreated?: number }> {
  return post<{ cardsCreated?: number }>(`/admin/orders/${orderNo}/manual-open`)
}
