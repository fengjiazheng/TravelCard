import { describe, expect, it } from 'vitest'
import { usePaging } from '../usePaging'

describe('usePaging.retreatIfOverflowed', () => {
  it('当前页有数据时不退页', () => {
    const p = usePaging()
    p.total.value = 41
    p.pageNo.value = 3
    expect(p.retreatIfOverflowed(1)).toBe(false)
    expect(p.pageNo.value).toBe(3)
  })

  it('第一页为空（真没有数据）时不退页', () => {
    const p = usePaging()
    p.total.value = 0
    p.pageNo.value = 1
    expect(p.retreatIfOverflowed(0)).toBe(false)
  })

  it('当前页没超出总页数时不退页（比如并发请求下 total 还没更新）', () => {
    const p = usePaging()
    p.total.value = 41
    p.pageNo.value = 3
    expect(p.retreatIfOverflowed(0)).toBe(false)
    expect(p.pageNo.value).toBe(3)
  })

  it('最后一页只剩一条、办结后退到新的最后一页', () => {
    const p = usePaging()
    p.total.value = 40
    p.pageNo.value = 3
    expect(p.retreatIfOverflowed(0)).toBe(true)
    expect(p.pageNo.value).toBe(2)
  })

  it('全部处理完退到第一页（至少是 1）', () => {
    const p = usePaging()
    p.total.value = 0
    p.pageNo.value = 2
    expect(p.retreatIfOverflowed(0)).toBe(true)
    expect(p.pageNo.value).toBe(1)
  })
})
