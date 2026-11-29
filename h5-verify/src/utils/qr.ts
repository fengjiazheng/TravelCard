/**
 * 二维码 / 卡号工具（纯函数，便于单测）。
 * 二维码内容约定（文档 5.5.1）：cardNo + "|" + dynamicCode。
 */

/** 卡号：YQ + 10 位数字，共 12 位 */
export const CARD_NO_PATTERN = /^YQ\d{10}$/

/** 去掉空白并转大写：手输时逐步调用，允许「yq26 0000 1234」这类输入 */
export function normalizeCardNo(input: string | null | undefined): string {
  if (!input) return ''
  return String(input).replace(/\s+/g, '').toUpperCase()
}

export function isValidCardNo(cardNo: unknown): cardNo is string {
  return typeof cardNo === 'string' && CARD_NO_PATTERN.test(cardNo)
}

export interface QrPayload {
  cardNo: string
  dynamicCode: string
}

/**
 * 解析二维码内容 cardNo|dynamicCode。
 * 不是两段、卡号格式不对、动态码为空 → 返回 null。
 */
export function parseQrPayload(text: string | null | undefined): QrPayload | null {
  if (!text) return null
  const parts = String(text).split('|')
  if (parts.length !== 2) return null
  const cardNo = normalizeCardNo(parts[0])
  const dynamicCode = parts[1].replace(/\s+/g, '')
  if (!isValidCardNo(cardNo) || !dynamicCode) return null
  return { cardNo, dynamicCode }
}

/**
 * 解码函数签名：接收一帧 ImageData，返回识别到的文本（识别不到返回 null）。
 * 组件通过 props 注入，方便以后替换成 jsQR / zxing（当前不加依赖，默认用浏览器原生 BarcodeDetector）。
 */
export type QrDecoder = (imageData: ImageData) => string | null | Promise<string | null>

interface BarcodeDetectorLike {
  detect(image: ImageData): Promise<Array<{ rawValue?: string }> | undefined>
}

/** 浏览器是否支持原生 BarcodeDetector（Chrome / Android WebView 支持；iOS Safari 不支持） */
export function isBarcodeDetectorSupported(): boolean {
  return typeof globalThis !== 'undefined' && typeof (globalThis as { BarcodeDetector?: unknown }).BarcodeDetector === 'function'
}

/** 默认解码器：浏览器原生 BarcodeDetector；不支持时返回 null（由调用方提示改用手输） */
export function createDefaultDecoder(): QrDecoder | null {
  if (!isBarcodeDetectorSupported()) return null
  const Ctor = (globalThis as unknown as { BarcodeDetector: new (opts?: { formats?: string[] }) => BarcodeDetectorLike }).BarcodeDetector
  let detector: BarcodeDetectorLike | null = null
  return async (imageData: ImageData) => {
    try {
      // 延迟创建：构造函数在部分浏览器上会抛错，放到第一次解码时再捕获
      detector ??= new Ctor({ formats: ['qr_code'] })
      const results = await detector.detect(imageData)
      const text = results?.[0]?.rawValue
      return text ? text.trim() : null
    } catch {
      return null
    }
  }
}
