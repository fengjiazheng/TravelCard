import { get, post, type PageResult } from './http'

/** 工会端团购单（文档 7.2.3 #2 / #39~#45） */

export interface ProductPrice {
  /** 1 工会 ｜ 2 市民 ｜ 3 学生 */
  channelType?: number
  channelName?: string
  price: string
  minQty?: number | null
  maxQty?: number | null
  note?: string
  soldOut?: boolean
}

export interface CardProduct {
  id: number
  productName: string
  benefitDesc?: string
  validDays?: number
  prices?: ProductPrice[]
}

/** #2 GET /products（公开接口） */
export function fetchProducts(): Promise<CardProduct[]> {
  return get<CardProduct[]>('/products')
}

export interface OrderAction {
  key: string
  label?: string
}

/** 收款账户（户名 / 开户行 / 账号）：文档只给了中文名，字段名由前端容错（后端实际返回 name / bank / account） */
export interface PayAccount {
  accountName?: string
  bankName?: string
  accountNo?: string
  accountNameMask?: string
  name?: string
  bank?: string
  account?: string
}

export interface InvoiceInfo {
  invoiceTitle?: string
  invoiceTaxNo?: string
  invoiceType?: number
  invoiceStatus?: number
  invoiceStatusName?: string
}

export interface ChannelOrder {
  id: number
  orderNo: string
  createTime?: string
  channelId?: number
  /** 列表 / 详情可能捎带的单位名（「单位信息」字段名文档未给出，容错取值） */
  channelName?: string
  contactName?: string
  contactMobileMask?: string
  productId?: number
  productName?: string
  cardQty: number
  unitPrice?: string
  totalAmount?: string
  /** 0 待提交 ｜ 1 待付款 ｜ 2 执行中 ｜ 3 已完成 ｜ 4 已取消 */
  status: number
  statusName?: string
  /** 1 兑换码 ｜ 2 名单开卡 */
  deliverMode: number
  /** 0 待付款 ｜ 1 已确认 */
  payStatus?: number
  payStatusName?: string
  source?: number
  /** 后端可选的可用操作（{key,label} 或字符串） */
  actions?: Array<OrderAction | string>
  contractFileUrl?: string | null
  invoice?: InvoiceInfo | null
  invoiceStatus?: number | null
  payAccount?: PayAccount | null
  bankAccount?: PayAccount | null
  generatedCount?: number
  activatedCount?: number
  remark?: string
}

export interface ChannelOrdersPage extends PageResult<ChannelOrder> {
  /** 「单位信息」字段名文档未给出：做可选 + 容错取值 */
  channelName?: string
  unitName?: string
  contactName?: string
  contactMobileMask?: string
  channelId?: number
}

export function fetchOrders(params: { pageNo: number; pageSize: number }): Promise<ChannelOrdersPage> {
  return get<ChannelOrdersPage>('/channel/orders', params)
}

/** #40 GET /channel/orders/{id}；2002（非本单位） */
export function fetchOrder(id: number | string): Promise<ChannelOrder> {
  return get<ChannelOrder>(`/channel/orders/${id}`)
}

/** #41 POST /channel/orders：先保存草稿（status=0）；1001（卡量不合法） */
export function createOrder(body: { cardQty: number; deliverMode: number; requestId: string }): Promise<{ id: number; orderNo?: string; unitPrice?: string; totalAmount?: string; status?: number }> {
  return post<{ id: number; orderNo?: string; unitPrice?: string; totalAmount?: string; status?: number }>('/channel/orders', body)
}

/** #42 POST /channel/orders/{id}/submit：status=1 待付款；1001（未上传合同 / 已提交） */
export function submitOrder(id: number | string, requestId: string): Promise<unknown> {
  return post<unknown>(`/channel/orders/${id}/submit`, { requestId })
}

/** #43 POST /channel/orders/{id}/contract {fileUrl}；1001（付款确认后不可替换） */
export function saveContract(id: number | string, fileUrl: string): Promise<{ contractFileUrl?: string }> {
  return post<{ contractFileUrl?: string }>(`/channel/orders/${id}/contract`, { fileUrl })
}

/** #44 POST /channel/orders/{id}/invoice；1001（税号格式错误） */
export function saveInvoice(id: number | string, body: { invoiceTitle: string; invoiceTaxNo: string; invoiceType: 1 | 2 }): Promise<unknown> {
  return post<unknown>(`/channel/orders/${id}/invoice`, body)
}

export interface CodesSummary {
  unused?: number
  used?: number
  invalid?: number
}

export interface OrderProgress {
  cardQty?: number
  activatedCount?: number
  unactivatedCount?: number
  verifyCount?: number
  /** 后端可能给小数（0.643）或百分数（64.3） */
  activationRate?: number | string
  redeemExpireDate?: string | null
  codesSummary?: CodesSummary
}

/** #45 GET /channel/orders/{id}/progress */
export function fetchProgress(id: number | string): Promise<OrderProgress> {
  return get<OrderProgress>(`/channel/orders/${id}/progress`)
}
