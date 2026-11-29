import { afterEach, describe, expect, it, vi } from 'vitest'
import { uuid } from '../uuid'

describe('uuid', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('crypto.randomUUID 可用时直接使用', () => {
    vi.stubGlobal('crypto', { randomUUID: () => '11111111-2222-4333-8444-555555555555' })
    expect(uuid()).toBe('11111111-2222-4333-8444-555555555555')
  })

  it('没有 randomUUID 时用 getRandomValues 兜底，格式为 v4', () => {
    vi.stubGlobal('crypto', { getRandomValues: (arr: Uint8Array) => arr.fill(7) })
    const id = uuid()
    expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })

  it('都没有时用 Math.random，仍然是合法 UUID', () => {
    vi.stubGlobal('crypto', undefined)
    expect(uuid()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
})
