/** 文件下载 / 文件名校验（纯浏览器 API，便于单测）。 */
import { formatMoney } from './format'

/** 把 Blob 保存成文件：createObjectURL + <a download>，用完立即 revokeObjectURL。 */
export function saveBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

/** 读 Blob 文本：Blob.text() 不可用时退回 FileReader */
export function readBlobText(blob: Blob): Promise<string> {
  if (typeof blob.text === 'function') return blob.text()
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result ?? ''))
    reader.onerror = () => reject(reader.error ?? new Error('read blob failed'))
    reader.readAsText(blob)
  })
}

/** 文件名里的非法字符替换为下划线 */
export function safeFilename(name: string): string {
  return name.replace(/[\\/:*?"<>|\s]+/g, '_')
}

/** 导出时间：YYYYMMDDHHmm */
export function fileStamp(d: Date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}${p(d.getHours())}${p(d.getMinutes())}`
}

/** 兑换码_{团购单号}_{YYYYMMDDHHmm}.xlsx（附录 D.3） */
export function codesExportFilename(orderNo: string, d: Date = new Date()): string {
  return `兑换码_${safeFilename(orderNo)}_${fileStamp(d)}.xlsx`
}

/** 对账单_{团购单号}_{YYYYMMDDHHmm}.xlsx（附录 D.4） */
export function statementExportFilename(orderNo: string, d: Date = new Date()): string {
  return `对账单_${safeFilename(orderNo)}_${fileStamp(d)}.xlsx`
}

/** 名单导入模板：不能放二进制 xlsx，用带 UTF-8 BOM 的 CSV 兜底（姓名、手机号、身份证号） */
export function rosterTemplateCsv(): string {
  return '﻿姓名,手机号,身份证号\r\n'
}

/** 文件大小文案 */
export function fileSizeText(bytes: number): string {
  return bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)}MB` : `${Math.round(bytes / 1024)}KB`
}

/** 导入模板的示例行（页面说明用） */
export const ROSTER_TEMPLATE_HEADERS = ['姓名', '手机号', '身份证号']

export { formatMoney }
