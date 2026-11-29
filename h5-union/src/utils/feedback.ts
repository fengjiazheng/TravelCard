import { closeToast, showDialog, showToast } from 'vant'

/**
 * 页面统一从这里弹提示 / 确认（页面不直接 import vant 的函数式弹窗，便于单测 mock）。
 */
export const BUSY_MESSAGE = '系统繁忙，请稍后重试'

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

export function confirmDialog(title: string, message: string, confirmText = '确认', cancelText = '取消'): Promise<boolean> {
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

export function busyToast(): void {
  toast(BUSY_MESSAGE)
}
