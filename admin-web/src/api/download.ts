import { ApiError, get, unwrapEnvelope, type ApiEnvelope } from './http'
import { readBlobText, saveBlob } from '../utils/download'

/**
 * 文件流下载（导出接口返回 xlsx 文件流且需要 Authorization 头）。
 * 不要用 window.open（带不上 token），统一走这里：先拿 Blob，再用 <a download> 触发保存。
 */

export { saveBlob }

/** GET 文件流并保存为 filename。后端若以 JSON 返回业务错误（code≠0），按普通接口一样抛 ApiError。 */
export async function downloadFile(
  url: string,
  params: Record<string, unknown> | undefined,
  filename: string,
): Promise<void> {
  const blob = await get<Blob>(url, params, { responseType: 'blob' })
  if (blob && blob.type && /json/i.test(blob.type)) {
    // 导出失败时后端返回 {code,msg}：解析后走统一错误处理，避免把错误 JSON 存成 xlsx
    const body = JSON.parse(await readBlobText(blob)) as ApiEnvelope<unknown>
    // code≠0 时 unwrapEnvelope 会抛出后端原始 ApiError（code + msg）
    unwrapEnvelope<unknown>(body)
    throw new ApiError(1001, '导出失败')
  }
  saveBlob(blob, filename)
}
