import { closeToast, showDialog, showToast } from 'vant'

/**
 * 页面统一从这里弹提示（页面不直接 import vant 的函数式弹窗，便于单测 mock）。
 */
import { BUSY_MESSAGE, NETWORK_MESSAGE, NETWORK_TITLE } from './verify-status'

export { BUSY_MESSAGE, NETWORK_MESSAGE, NETWORK_TITLE }

export function toast(message: string, duration = 2000): void {
  showToast({ message, duration, forbidClick: false })
}

export function loading(message = '加载中…'): void {
  showToast({ message, type: 'loading', duration: 0, forbidClick: true })
}

export function hideLoading(): void {
  closeToast()
}

export function alertDialog(title: string, message: string, confirmText = '知道了'): Promise<void> {
  return showDialog({ title, message, confirmButtonText: confirmText, closeOnClickOverlay: false }).then(
    () => undefined,
    () => undefined,
  )
}

export function confirmDialog(
  title: string,
  message: string,
  confirmText = '确认',
  cancelText = '取消',
): Promise<boolean> {
  return showDialog({
    title,
    message,
    showCancelButton: true,
    confirmButtonText: confirmText,
    cancelButtonText: cancelText,
    closeOnClickOverlay: false,
  }).then(
    () => true,
    () => false,
  )
}

/** 查卡 / 核销请求超时或网络错误时的统一弹窗（不显示为核销失败） */
export function networkDialog(): Promise<void> {
  return alertDialog(NETWORK_TITLE, `${NETWORK_MESSAGE}。请按纸质登记表登记后放行，不要在系统里重复操作。`, '知道了')
}

export function busyToast(): void {
  toast(BUSY_MESSAGE)
}
