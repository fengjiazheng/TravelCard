import { ApiError } from '../api/http'

/** 通用错误处理（纯函数）：页面不直接 import http.ts 的 ApiError。 */
export const BUSY_MESSAGE = '系统繁忙，请稍后重试'

/** ApiError 的错误码；其它异常返回 undefined */
export function apiErrorCode(err: unknown): number | undefined {
  return err instanceof ApiError ? err.code : undefined
}

/** 可展示的错误文案：ApiError 用 msg，9001 用统一文案 */
export function apiErrorMessage(err: unknown, fallback?: string): string {
  if (err instanceof ApiError) return err.code === 9001 ? BUSY_MESSAGE : err.message || fallback || '请求失败'
  if (err instanceof Error && err.message) return err.message
  return fallback ?? BUSY_MESSAGE
}

/** 1001（参数 / 业务校验失败）或 7002（状态不允许）的 msg 由后端给出，直接展示 */
export function isBizError(err: unknown): boolean {
  const code = apiErrorCode(err)
  return code === 1001 || code === 7002 || code === 7003
}
