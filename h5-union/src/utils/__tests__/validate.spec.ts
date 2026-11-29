import { describe, expect, it } from 'vitest'
import { isValidMobile, isValidQty, isValidSmsCode, isValidTaxNo, maskInviteCode } from '../validate'

describe('validate', () => {
  it('手机号 11 位、1 开头', () => {
    expect(isValidMobile('13800005678')).toBe(true)
    expect(isValidMobile('23800005678')).toBe(false)
    expect(isValidMobile('1380000567')).toBe(false)
    expect(isValidMobile('')).toBe(false)
    expect(isValidMobile(' 13800005678 ')).toBe(true)
  })
  it('验证码 6 位数字', () => {
    expect(isValidSmsCode('482913')).toBe(true)
    expect(isValidSmsCode('48291')).toBe(false)
    expect(isValidSmsCode('482a13')).toBe(false)
    expect(isValidSmsCode('')).toBe(false)
  })
  it('税号 15 / 18 / 20 位数字字母', () => {
    expect(isValidTaxNo('11140300XXXXXXX')).toBe(true) // 15
    expect(isValidTaxNo('11140300XXXXXXXXXX')).toBe(true) // 18
    expect(isValidTaxNo('11140300XXXXXXXXXXXX')).toBe(true) // 20
    expect(isValidTaxNo('11140300XXXXXXXX')).toBe(false) // 16
    expect(isValidTaxNo('11140300XXXXXXX!')).toBe(false)
    expect(isValidTaxNo('')).toBe(false)
    expect(isValidTaxNo('11140300abcd')).toBe(false)
  })
  it('卡量边界：1 / 200000 有效；0 / 200001 / 1.5 无效', () => {
    expect(isValidQty(1)).toBe(true)
    expect(isValidQty(200000)).toBe(true)
    expect(isValidQty(0)).toBe(false)
    expect(isValidQty(200001)).toBe(false)
    expect(isValidQty(1.5)).toBe(false)
    expect(isValidQty(-1)).toBe(false)
  })
  it('邀请码掩码', () => {
    expect(maskInviteCode('YQGH001')).toBe('YQ****01')
    expect(maskInviteCode('ABCD')).toBe('ABCD')
    expect(maskInviteCode('ABC')).toBe('ABC')
    expect(maskInviteCode('')).toBe('')
  })
})
