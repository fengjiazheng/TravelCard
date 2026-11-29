import { describe, expect, it } from 'vitest'
import { isValidAccount, isValidNewPassword, isValidPasswordLength } from '../validate'

describe('validate', () => {
  it('账号 4~20 位字母数字', () => {
    expect(isValidAccount('nzguest01')).toBe(true)
    expect(isValidAccount('ab')).toBe(false)
    expect(isValidAccount('a'.repeat(21))).toBe(false)
    expect(isValidAccount('张师傅')).toBe(false)
    expect(isValidAccount('nzg uest')).toBe(false)
  })
  it('密码 8~20 位', () => {
    expect(isValidPasswordLength('12345678')).toBe(true)
    expect(isValidPasswordLength('1234567')).toBe(false)
    expect(isValidPasswordLength('1'.repeat(21))).toBe(false)
  })
  it('新密码须同时含字母和数字', () => {
    expect(isValidNewPassword('abcd1234')).toBe(true)
    expect(isValidNewPassword('12345678')).toBe(false)
    expect(isValidNewPassword('abcdefgh')).toBe(false)
    expect(isValidNewPassword('abc 1234')).toBe(false)
    expect(isValidNewPassword('a1')).toBe(false)
  })
})
