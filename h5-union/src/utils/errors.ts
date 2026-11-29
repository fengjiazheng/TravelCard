import { ApiError } from '../api/http'
import { BUSY_MESSAGE } from './feedback'

/** 通用错误处理（纯函数）：页面不直接 import http.ts 的 ApiError。 */

export function apiErrorCode(err: unknown): number | undefined {
  return err instanceof ApiError ? err.code : undefined
}

/** 可展示的错误文案：ApiError 用 msg，9001 用统一文案 */
export function apiErrorMessage(err: unknown, fallback?: string): string {
  if (err instanceof ApiError) return err.code === 9001 ? BUSY_MESSAGE : err.message || fallback || '请求失败'
  if (err instanceof Error && err.message) return err.message
  return fallback ?? BUSY_MESSAGE
}
