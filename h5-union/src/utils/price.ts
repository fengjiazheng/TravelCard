import type { ProductPrice } from '../api/order'

/** 阶梯价（纯函数；金额用整数分运算，避免浮点误差） */

/**
 * 按卡量匹配阶梯价：
 * - 优先用 prices 里的 minQty / maxQty 区间（任一规则带区间时，只在带区间的规则里找）
 * - 没有区间信息时按文档默认：≥1 万张取低价，不足取高价
 * - 有 channelType 时只看工会（1）的规则
 */
export function matchTierPrice(qty: number, prices: ProductPrice[] | null | undefined): ProductPrice | null {
  if (!prices || prices.length === 0) return null
  const union = prices.filter((p) => p.channelType === undefined || p.channelType === null || p.channelType === 1)
  const list = union.length ? union : prices
  const withRange = list.filter((p) => (p.minQty !== undefined && p.minQty !== null) || (p.maxQty !== undefined && p.maxQty !== null))
  if (withRange.length) {
    const hit = withRange.find((p) => qty >= (p.minQty ?? 0) && qty <= (p.maxQty ?? Number.MAX_SAFE_INTEGER))
    if (hit) return hit
  }
  const sorted = [...list].sort((a, b) => toCents(a.price) - toCents(b.price))
  return qty >= 10000 ? sorted[0] ?? null : sorted[sorted.length - 1] ?? null
}

/** '88.00' → 8800 */
export function toCents(v: string | number): number {
  const n = typeof v === 'number' ? v : Number(v)
  if (!Number.isFinite(n)) return 0
  return Math.round(n * 100)
}

/** 整数分 → '1760000.00' */
export function centsToAmount(cents: number): string {
  const neg = cents < 0 ? '-' : ''
  const abs = Math.abs(cents)
  return `${neg}${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`
}

/** 订单金额 = 卡量 × 单价（整数分）；20000 × 88 → '1760000.00' */
export function calcTotal(qty: number, price: string | number): string {
  return centsToAmount(toCents(price) * Math.trunc(qty))
}

/** 阶梯文案：≥1 万张 / 不足 1 万张 / 1 ~ 9999 */
export function tierText(p: ProductPrice): string {
  const min = p.minQty
  const max = p.maxQty
  if (min !== undefined && min !== null && max !== undefined && max !== null) return `${min} ~ ${max} 张`
  if (min !== undefined && min !== null) return `≥ ${min} 张`
  if (max !== undefined && max !== null) return `≤ ${max} 张`
  return p.note || ''
}
