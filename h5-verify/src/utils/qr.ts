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

/** 解码器用的哪一档：native 浏览器原生 BarcodeDetector；jsqr 纯 JS 兜底（iOS 微信 / Safari） */
export type DecoderKind = 'native' | 'jsqr'

/**
 * 解码函数签名：接收一帧 ImageData，返回识别到的文本（识别不到返回 null）。
 * 组件通过 props 注入；kind 标明用的是原生还是 jsQR，ScanPanel 据此决定取帧间隔和帧大小。
 */
export type QrDecoder = ((imageData: ImageData) => string | null | Promise<string | null>) & {
  kind?: DecoderKind
  /** jsQR 档位：库加载完成的标记（成功 true，加载失败 false）；原生档位没有这个属性 */
  ready?: Promise<boolean>
}

interface BarcodeDetectorLike {
  detect(image: ImageData): Promise<Array<{ rawValue?: string } | undefined>>
}

/** 浏览器是否支持原生 BarcodeDetector（Chrome / Android WebView 支持；iOS Safari、iOS 微信不支持） */
export function isBarcodeDetectorSupported(): boolean {
  return typeof globalThis !== 'undefined' && typeof (globalThis as { BarcodeDetector?: unknown }).BarcodeDetector === 'function'
}

type JsQrFn = typeof import('jsqr').default
let jsQrLoading: Promise<JsQrFn | null> | null = null

/**
 * jsQR（约 100 KB gzip）只有原生 BarcodeDetector 不可用时才需要：动态 import，不打进首屏包。
 * 加载失败（弱网、断网）resolve 为 null，页面照常引导手输。
 */
function loadJsQr(): Promise<JsQrFn | null> {
  jsQrLoading ??= import('jsqr')
    .then((m) => m.default ?? null)
    .catch(() => null)
  return jsQrLoading
}

/**
 * 纯 JS 兜底解码器：jsQR(imageData.data, width, height)。
 * 库是异步加载的：加载完成前调用返回 null，`decode.ready` 在加载结束时给出结果（成功 true / 失败 false）。
 * 解码本身是同步的、会占一些 CPU，调用方按 150ms 取一帧。
 */
export function createJsQrDecoder(): QrDecoder {
  let jsQr: JsQrFn | null = null
  const ready = loadJsQr().then((fn) => {
    jsQr = fn
    return fn !== null
  })
  const decode: QrDecoder = (imageData: ImageData) => {
    if (!jsQr) return null
    try {
      const code = jsQr(imageData.data, imageData.width, imageData.height)
      const text = code?.data
      return text ? text.trim() : null
    } catch {
      return null
    }
  }
  decode.kind = 'jsqr'
  decode.ready = ready
  return decode
}

/**
 * 默认解码器：浏览器原生 BarcodeDetector 可用就用原生（快、省电），否则用 jsQR（异步加载，见 createJsQrDecoder）。
 */
export function createDefaultDecoder(): QrDecoder {
  if (isBarcodeDetectorSupported()) {
    const Ctor = (globalThis as unknown as { BarcodeDetector: new (opts?: { formats?: string[] }) => BarcodeDetectorLike }).BarcodeDetector
    let detector: BarcodeDetectorLike | null = null
    const decode: QrDecoder = async (imageData: ImageData) => {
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
    decode.kind = 'native'
    return decode
  }
  return createJsQrDecoder()
}

/** 解码器的档位（没有标记的旧式解码器按原生处理） */
export function decoderKind(decoder: QrDecoder | null | undefined): DecoderKind {
  return decoder?.kind === 'jsqr' ? 'jsqr' : 'native'
}
