import { get, post } from './http'

/** #71~#72 权益（O/S）：修改 settlePrice 须带 changeOrderNo 与 changeEffectiveDate */

export interface Benefit {
  id: number
  merchantId: number
  merchantName?: string
  productId: number
  productName?: string
  /** 1 免首道门票 ｜ 2 折扣 ｜ 3 免费体验 */
  benefitType: number
  discountRate?: number | string | null
  limitPerDay?: number
  limitPerYear?: number
  /** 每项 YYYY-MM-DD~YYYY-MM-DD 或单个 YYYY-MM-DD；回显兼容 JSON 字符串与数组 */
  excludeDates?: string[] | string | null
  settlePrice: string
  validFrom?: string
  validTo?: string
  benefitDesc?: string
  status?: number
  changeOrderNo?: string
  changeEffectiveDate?: string
}

export type BenefitBody = Omit<Benefit, 'id' | 'merchantName' | 'productName'>

export function fetchBenefits(params: { merchantId?: number | ''; productId?: number | '' } = {}): Promise<Benefit[]> {
  const q: Record<string, unknown> = {}
  if (params.merchantId !== '' && params.merchantId !== undefined && params.merchantId !== null) q.merchantId = params.merchantId
  if (params.productId !== '' && params.productId !== undefined && params.productId !== null) q.productId = params.productId
  return get<Benefit[]>('/admin/benefits', q)
}

/** #72：id 有则编辑；1001（商户 × 产品重复 / 改单价缺变更单号） */
export function saveBenefit(body: BenefitBody & { id?: number }): Promise<unknown> {
  return post<unknown>('/admin/benefits', body)
}
