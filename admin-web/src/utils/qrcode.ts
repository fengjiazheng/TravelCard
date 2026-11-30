// 工会入口二维码：把入口链接编成模块矩阵（qrcode-encoder.js，复制自小程序），画到 canvas 上导出 PNG 下载（第五轮 C，纯前端）。
import { encode } from './qrcode-encoder'
import { saveBlob, safeFilename } from './download'

/** 四边留白（模块数）与每个模块的像素；深色用石青、浅色用白 */
export const QR_MARGIN_MODULES = 4
export const QR_MODULE_PX = 8
export const QR_DARK = '#1C2F36'
export const QR_LIGHT = '#FFFFFF'

export interface QrRenderOptions {
  margin?: number
  scale?: number
  dark?: string
  light?: string
}

/** 编码并画到一个离屏 canvas（不挂到页面上） */
export function renderQrCanvas(text: string, opts: QrRenderOptions = {}): HTMLCanvasElement {
  const margin = opts.margin ?? QR_MARGIN_MODULES
  const scale = opts.scale ?? QR_MODULE_PX
  const q = encode(text, { ecc: 'M' })
  const size = (q.size + margin * 2) * scale
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('当前浏览器不支持 canvas')
  ctx.fillStyle = opts.light ?? QR_LIGHT
  ctx.fillRect(0, 0, size, size)
  ctx.fillStyle = opts.dark ?? QR_DARK
  for (let y = 0; y < q.size; y++) {
    for (let x = 0; x < q.size; x++) {
      if (q.modules[y][x]) ctx.fillRect((x + margin) * scale, (y + margin) * scale, scale, scale)
    }
  }
  return canvas
}

/** PNG Blob；canvas.toBlob 不可用时退回 dataURL 解码 */
export function qrPngBlob(text: string, opts: QrRenderOptions = {}): Promise<Blob> {
  const canvas = renderQrCanvas(text, opts)
  if (typeof canvas.toBlob === 'function') {
    return new Promise<Blob>((resolve, reject) => {
      canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('二维码生成失败'))), 'image/png')
    })
  }
  return fetch(canvas.toDataURL('image/png')).then((r) => r.blob())
}

/** 文件名：工会入口-<单位名>.png（文件名里的非法字符换成下划线） */
export function channelEntryQrFilename(channelName: string): string {
  return `工会入口-${safeFilename(channelName || '')}.png`
}

/** 生成并下载入口二维码 PNG */
export async function downloadEntryQrPng(entryUrl: string, channelName: string, opts: QrRenderOptions = {}): Promise<void> {
  const blob = await qrPngBlob(entryUrl, opts)
  saveBlob(blob, channelEntryQrFilename(channelName))
}
