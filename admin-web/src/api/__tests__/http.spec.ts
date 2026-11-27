import { describe, expect, it } from 'vitest'
import { ApiError, unwrapEnvelope } from '../http'

describe('unwrapEnvelope', () => {
  it('code=0 返回 data', () => {
    expect(unwrapEnvelope({ code: 0, msg: 'ok', data: { a: 1 } })).toEqual({ a: 1 })
  })
  it('非 0 抛 ApiError 并带上 code / msg / traceId', () => {
    try {
      unwrapEnvelope({ code: 3007, msg: '今日已在本景区核销过（09:12）', data: null, traceId: 't1' })
      throw new Error('should not reach')
    } catch (e) {
      expect(e).toBeInstanceOf(ApiError)
      expect((e as ApiError).code).toBe(3007)
      expect((e as ApiError).message).toContain('09:12')
      expect((e as ApiError).traceId).toBe('t1')
    }
  })
})
