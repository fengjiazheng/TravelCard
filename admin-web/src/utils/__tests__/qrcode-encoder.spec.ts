import { describe, expect, it } from 'vitest'
import { ALIGNMENT_POSITIONS, byteCapacity, encode } from '../qrcode-encoder'

const ENTRY = 'https://card.xxx.com/gh/YQGH001'

/** 探测图形（7×7）：中心 3×3 和外框是深色，中间一圈浅色 */
function expectFinder(m: number[][], cx: number, cy: number): void {
  for (let dy = -3; dy <= 3; dy++) {
    for (let dx = -3; dx <= 3; dx++) {
      const dist = Math.max(Math.abs(dx), Math.abs(dy))
      expect(m[cy + dy][cx + dx]).toBe(dist !== 2 ? 1 : 0)
    }
  }
}

describe('qrcode-encoder（工会入口二维码）', () => {
  it('编码入口链接得到方阵，尺寸是奇数且 = 版本 × 4 + 17', () => {
    const q = encode(ENTRY)
    expect(q.modules.length).toBe(q.size)
    q.modules.forEach((row) => expect(row.length).toBe(q.size))
    expect(q.size % 2).toBe(1)
    expect(q.size).toBe(q.version * 4 + 17)
    // 31 字节：v2-M 容量 26 放不下，v3-M 容量 44 → 版本 3，边长 29
    expect(q.version).toBe(3)
    expect(q.size).toBe(29)
    expect(byteCapacity(2, 'M')).toBeLessThan(ENTRY.length)
    expect(byteCapacity(3, 'M')).toBeGreaterThanOrEqual(ENTRY.length)
    // 每个模块只有 0 / 1
    for (const row of q.modules) for (const v of row) expect(v === 0 || v === 1).toBe(true)
  })

  it('三个角都有定位图案（7×7 深色外框），右下角是校正图形', () => {
    const q = encode(ENTRY)
    const m = q.modules
    const n = q.size
    expectFinder(m, 3, 3)
    expectFinder(m, n - 4, 3)
    expectFinder(m, 3, n - 4)
    for (let i = 0; i < 7; i++) {
      expect(m[0][i]).toBe(1)
      expect(m[6][i]).toBe(1)
      expect(m[i][0]).toBe(1)
      expect(m[i][6]).toBe(1)
    }
    // 定位图形外面一圈是浅色分隔符
    for (let i = 0; i <= 7; i++) {
      expect(m[7][i]).toBe(0)
      expect(m[i][7]).toBe(0)
    }
    // 校正图形（5×5）：在右下角，外框和中心深色、中间一圈浅色
    const c = ALIGNMENT_POSITIONS[q.version][1]
    for (let dy = -2; dy <= 2; dy++) {
      for (let dx = -2; dx <= 2; dx++) {
        expect(m[c + dy][c + dx]).toBe(Math.max(Math.abs(dx), Math.abs(dy)) !== 1 ? 1 : 0)
      }
    }
  })

  it('同一输入两次编码结果一致；空内容也能编', () => {
    expect(encode(ENTRY)).toEqual(encode(ENTRY))
    expect(encode('').size).toBe(21)
  })

  it('超长内容抛错', () => {
    expect(() => encode('a'.repeat(214))).toThrow(/too long/)
  })
})
