/** 文件下载工具（纯浏览器 API，便于单测）。 */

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

/** 读 Blob 文本：Blob.text() 不可用时（旧内核 / jsdom）退回 FileReader */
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

/**
 * 结算明细文件名（附录 D.5）：结算明细_{景区}_{月份}_v{版本}.xlsx，取不到的字段可省略。
 */
export function statementExportFilename(statement: {
  merchantName?: string
  settleMonth?: string
  version?: number
}): string {
  const parts = ['结算明细', statement.merchantName || '', statement.settleMonth || '']
  const base = parts.filter(Boolean).join('_')
  const version = statement.version !== undefined && statement.version !== null ? `_v${statement.version}` : ''
  return `${safeFilename(base)}${version}.xlsx`
}
