import { describe, expect, it } from 'vitest'
import { calcTotal, matchTierPrice, toCents, tierText } from '../price'
import type { ProductPrice } from '../../api/order'

const unionTiers: ProductPrice[] = [
  { channelType: 1, price: '93.00', minQty: 1, maxQty: 9999 },
  { channelType: 1, price: '88.00', minQty: 10000, maxQty: 200000 },
]

describe('matchTierPrice', () => {
  it('≥1 万张取低价（88），不足取高价（93）', () => {
    expect(matchTierPrice(20000, unionTiers)?.price).toBe('88.00')
    expect(matchTierPrice(9999, unionTiers)?.price).toBe('93.00')
    expect(matchTierPrice(1, unionTiers)?.price).toBe('93.00')
    expect(matchTierPrice(10000, unionTiers)?.price).toBe('88.00')
    expect(matchTierPrice(200000, unionTiers)?.price).toBe('88.00')
  })
  it('带 minQty / maxQty 的规则按区间匹配；区间外取最近的（≥1 万低价 / 不足高价）', () => {
    const rules: ProductPrice[] = [
      { channelType: 1, price: '95.00', minQty: 1, maxQty: 100 },
      { channelType: 1, price: '80.00', minQty: 101, maxQty: 500 },
    ]
    expect(matchTierPrice(50, rules)?.price).toBe('95.00')
    expect(matchTierPrice(300, rules)?.price).toBe('80.00')
    expect(matchTierPrice(20000, rules)?.price).toBe('80.00')
  })
  it('只看工会（channelType=1）的规则', () => {
    const mixed: ProductPrice[] = [
      { channelType: 2, price: '98.00', minQty: 1, maxQty: 999999 },
      { channelType: 1, price: '88.00' },
    ]
    expect(matchTierPrice(500, mixed)?.price).toBe('88.00')
  })
  it('没有区间信息时按文档默认；channelType 缺失的规则也算工会价', () => {
    expect(matchTierPrice(500, [{ price: '93.00' }, { price: '88.00' }])?.price).toBe('93.00')
    expect(matchTierPrice(20000, [{ price: '93.00' }, { price: '88.00' }])?.price).toBe('88.00')
  })
  it('空列表 / 非法卡量', () => {
    expect(matchTierPrice(1, [])).toBeNull()
    expect(matchTierPrice(1, null)).toBeNull()
    expect(matchTierPrice(1, undefined)).toBeNull()
  })
  it('tierText', () => {
    expect(tierText(unionTiers[0])).toBe('1 ~ 9999 张')
    expect(tierText({ price: '88.00', minQty: 10000 })).toBe('≥ 10000 张')
    expect(tierText({ price: '88.00', note: '1 万张及以上' })).toBe('1 万张及以上')
  })
})

describe('calcTotal（金额用整数分运算）', () => {
  it('20000 × 88 → "1760000.00"', () => {
    expect(calcTotal(20000, '88.00')).toBe('1760000.00')
  })
  it('3000 × 93 → "279000.00"', () => {
    expect(calcTotal(3000, '93.00')).toBe('279000.00')
  })
  it('1 × 98 → "98.00"；0 张 → "0.00"', () => {
    expect(calcTotal(1, '98')).toBe('98.00')
    expect(calcTotal(0, '88.00')).toBe('0.00')
  })
  it('toCents / 浮点精度', () => {
    expect(toCents('88.00')).toBe(8800)
    expect(toCents(98)).toBe(9800)
    expect(calcTotal(3, '33.30')).toBe('99.90')
    expect(calcTotal(7, '0.1')).toBe('0.70')
  })
})
