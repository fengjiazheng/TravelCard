import { describe, expect, it } from 'vitest'
import { formatMoney } from '../format'

describe('formatMoney', () => {
  it('千分位 + 两位小数', () => {
    expect(formatMoney('1760000.00')).toBe('¥1,760,000.00')
    expect(formatMoney('98')).toBe('¥98.00')
  })
  it('负数用全角减号', () => {
    expect(formatMoney('-3860.00')).toBe('−¥3,860.00')
  })
  it('空值', () => {
    expect(formatMoney(null)).toBe('¥0.00')
  })
})
