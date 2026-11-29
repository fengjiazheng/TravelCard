import { describe, expect, it } from 'vitest'
import { CARD_NO_PATTERN, isBarcodeDetectorSupported, isValidCardNo, normalizeCardNo, parseQrPayload } from '../qr'

describe('normalizeCardNo', () => {
  it('去空格并转大写', () => {
    expect(normalizeCardNo('yq26 0000 1234')).toBe('YQ2600001234')
    expect(normalizeCardNo(' YQ2600001234 ')).toBe('YQ2600001234')
  })
  it('空值返回空串', () => {
    expect(normalizeCardNo('')).toBe('')
    expect(normalizeCardNo(null)).toBe('')
    expect(normalizeCardNo(undefined)).toBe('')
  })
})

describe('isValidCardNo', () => {
  it('YQ + 10 位数字', () => {
    expect(isValidCardNo('YQ2600001234')).toBe(true)
    expect(isValidCardNo('yq2600001234')).toBe(false)
    expect(isValidCardNo('YQ260000123')).toBe(false)
    expect(isValidCardNo('YQ26000012345')).toBe(false)
    expect(isValidCardNo('AB2600001234')).toBe(false)
    expect(isValidCardNo(123)).toBe(false)
  })
  it('CARD_NO_PATTERN 与 isValidCardNo 一致', () => {
    expect(CARD_NO_PATTERN.test('YQ2600001234')).toBe(true)
  })
})

describe('parseQrPayload', () => {
  it('cardNo|dynamicCode → 两段，卡号转大写', () => {
    expect(parseQrPayload('yq2600001234|K7M2-9XQA-3BFD')).toEqual({ cardNo: 'YQ2600001234', dynamicCode: 'K7M2-9XQA-3BFD' })
  })
  it('动态码里的空格被去掉', () => {
    expect(parseQrPayload('YQ2600001234|K7M2 9XQA 3BFD')?.dynamicCode).toBe('K7M29XQA3BFD')
  })
  it('段数不对 / 卡号不对 / 动态码为空 → null', () => {
    expect(parseQrPayload('YQ2600001234')).toBeNull()
    expect(parseQrPayload('a|b|c')).toBeNull()
    expect(parseQrPayload('ABC|K7M2')).toBeNull()
    expect(parseQrPayload('YQ2600001234|')).toBeNull()
    expect(parseQrPayload('')).toBeNull()
    expect(parseQrPayload(null)).toBeNull()
  })
})

describe('isBarcodeDetectorSupported', () => {
  it('jsdom 里没有 BarcodeDetector → false', () => {
    expect(isBarcodeDetectorSupported()).toBe(false)
  })
})
