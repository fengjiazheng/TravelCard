import { ElMessage, ElMessageBox } from 'element-plus'
import { apiErrorMessage } from './errors'

/**
 * 页面统一从这里弹提示 / 二次确认（页面不直接 import element-plus 的函数式 API，便于单测 mock）。
 */

export function success(message: string): void {
  ElMessage.success(message)
}

export function error(message: string): void {
  ElMessage.error(message)
}

export function info(message: string): void {
  ElMessage.info(message)
}

/** 把接口异常展示为错误提示，返回展示的文案 */
export function showApiError(err: unknown, fallback?: string): string {
  const msg = apiErrorMessage(err, fallback)
  ElMessage.error(msg)
  return msg
}

/** 二次确认（危险 / 不可逆操作）；返回 true 表示用户确认 */
export function confirmBox(
  message: string,
  title = '请确认',
  options: { type?: 'warning' | 'info' | 'error'; confirmText?: string; cancelText?: string } = {},
): Promise<boolean> {
  return ElMessageBox.confirm(message, title, {
    type: options.type ?? 'warning',
    confirmButtonText: options.confirmText ?? '确认',
    cancelButtonText: options.cancelText ?? '取消',
    closeOnClickModal: false,
  }).then(
    () => true,
    () => false,
  )
}
