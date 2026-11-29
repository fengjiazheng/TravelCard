import { get, post, put, type PageResult } from './http'

/** #51~#55 卡产品与价格规则（O/S） */

export interface CardProduct {
  id: number
  productName: string
  validDays?: number
  realnameLimitDays?: number
  benefitDesc?: string
  usageRules?: string
  refundRuleText?: string
  sort?: number
  /** 上架 / 下架 */
  status?: number
  statusName?: string
  goodsId?: number
  createTime?: string
  updateTime?: string
}

export type ProductBody = Omit<CardProduct, 'id' | 'statusName' | 'goodsId' | 'createTime' | 'updateTime'>

export function fetchProducts(params: { pageNo: number; pageSize: number; status?: number | '' }): Promise<PageResult<CardProduct>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  if (params.status !== '' && params.status !== undefined && params.status !== null) q.status = params.status
  return get<PageResult<CardProduct>>('/admin/products', q)
}

/** #52：返回 id、goodsId */
export function createProduct(body: ProductBody): Promise<{ id?: number; goodsId?: number }> {
  return post<{ id?: number; goodsId?: number }>('/admin/products', body)
}

/** #53：同 #52 + status（上下架） */
export function updateProduct(id: number, body: ProductBody & { status?: number }): Promise<unknown> {
  return put<unknown>(`/admin/products/${id}`, body)
}

export interface PriceRule {
  id: number
  productId: number
  /** 1 工会 ｜ 2 市民 ｜ 3 学生 */
  channelType: number
  price: string
  minQty?: number
  maxQty?: number
  /** 0 为不限 */
  stockLimit?: number
  soldCount?: number
  startTime?: string
  endTime?: string
  status?: number
  productName?: string
}

export interface PriceRuleBody {
  id?: number
  productId: number
  channelType: number
  price: string
  minQty?: number | null
  maxQty?: number | null
  stockLimit?: number
  startTime?: string
  endTime?: string
  status?: number
  /** 修改学生卡限量时必填（超管二次确认） */
  superPassword?: string
}

export function fetchPriceRules(productId: number | string): Promise<PriceRule[]> {
  return get<PriceRule[]>('/admin/price-rules', { productId })
}

/** #55：id 有则编辑；2002（非超管修改限量 / 二次确认失败）、1001（阶梯区间重叠） */
export function savePriceRule(body: PriceRuleBody): Promise<unknown> {
  return post<unknown>('/admin/price-rules', body)
}
