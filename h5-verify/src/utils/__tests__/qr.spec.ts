import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  CARD_NO_PATTERN,
  createDefaultDecoder,
  createJsQrDecoder,
  decoderKind,
  isBarcodeDetectorSupported,
  isValidCardNo,
  normalizeCardNo,
  parseQrPayload,
} from '../qr'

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

describe('扫码兜底：原生 BarcodeDetector 可用就用原生，否则 jsQR', () => {
  const g = globalThis as { BarcodeDetector?: unknown }

  function blankImage(w = 21, h = 21, value = 255): ImageData {
    const data = new Uint8ClampedArray(w * h * 4)
    for (let i = 0; i < data.length; i += 4) {
      data[i] = value
      data[i + 1] = value
      data[i + 2] = value
      data[i + 3] = 255
    }
    return { data, width: w, height: h } as ImageData
  }

  afterEach(() => {
    delete g.BarcodeDetector
  })

  it('没有 BarcodeDetector 时 createDefaultDecoder() 仍返回解码函数，标记为 jsqr', () => {
    delete g.BarcodeDetector
    const decoder = createDefaultDecoder()
    expect(typeof decoder).toBe('function')
    expect(decoderKind(decoder)).toBe('jsqr')
    expect(decoderKind(() => null)).toBe('native')
  })

  it('jsQR 解码器：库异步加载，加载完成后空白图识别不到返回 null，不抛错', async () => {
    const decoder = createJsQrDecoder()
    expect(decoderKind(decoder)).toBe('jsqr')
    // 加载完成前调用不抛错
    expect(await decoder(blankImage())).toBeNull()
    await expect(decoder.ready).resolves.toBe(true)
    expect(await decoder(blankImage())).toBeNull()
    expect(await decoder(blankImage(32, 32, 0))).toBeNull()
  })

  it('jsQR 只在需要时才加载：有原生 BarcodeDetector 时不创建 jsQR 档位', () => {
    g.BarcodeDetector = class {
      detect = vi.fn(async () => [])
    }
    const decoder = createDefaultDecoder()
    expect(decoderKind(decoder)).toBe('native')
    expect(decoder.ready).toBeUndefined()
  })

  it('有 BarcodeDetector 时用原生：detect 返回 rawValue', async () => {
    const detect = vi.fn(async () => [{ rawValue: ' YQ2600001234|K7M2-9XQA-3BFD ' }])
    g.BarcodeDetector = class {
      detect = detect
    }
    expect(isBarcodeDetectorSupported()).toBe(true)
    const decoder = createDefaultDecoder()
    expect(decoderKind(decoder)).toBe('native')
    const text = await decoder!(blankImage())
    expect(text).toBe('YQ2600001234|K7M2-9XQA-3BFD')
    expect(detect).toHaveBeenCalledTimes(1)
  })

  it('原生 detect 抛错时返回 null，不把异常抛给取帧循环', async () => {
    g.BarcodeDetector = class {
      detect = vi.fn(async () => {
        throw new Error('boom')
      })
    }
    const decoder = createDefaultDecoder()
    expect(await decoder!(blankImage())).toBeNull()
  })
})
