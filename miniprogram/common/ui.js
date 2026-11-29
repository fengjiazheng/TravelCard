// 页面通用的小工具（依赖 wx，不做单测）：toast、错误文案、登录、复制、确认框。
const auth = require('../utils/auth')

function toast(title, icon) {
  if (typeof wx === 'undefined') return
  wx.showToast({ title: String(title === undefined || title === null ? '' : title), icon: icon || 'none', duration: 2000 })
}

/** 是否网络层错误（utils/request.js 的 ApiError -1 / -2）。 */
function isNetworkError(err) {
  return !!(err && (err.code === -1 || err.code === -2))
}

/** 后端原始 msg（ApiError.rawMsg）；为空返回 ''。用于「优先用接口 msg，为空时用指定文案」的场景。 */
function backendMsg(err) {
  if (!err) return ''
  if (typeof err.rawMsg === 'string') return err.rawMsg.trim()
  return typeof err.message === 'string' && err.message !== '请求失败' ? err.message.trim() : ''
}

/**
 * 把异常转成给用户看的文案（全局约定 3）：
 * 9001 → 「系统繁忙，请稍后重试」；网络错误 → 「网络异常，请检查网络」；其余优先用后端 msg。
 */
function errorText(err) {
  if (!err) return '请求失败'
  if (err.code === 9001) return '系统繁忙，请稍后重试'
  if (isNetworkError(err)) return '网络异常，请检查网络'
  return err.message || '请求失败'
}

function toastError(err) {
  toast(errorText(err))
}

/** 需要登录态的接口前调用；失败时 toast 并 reject，页面留在原地。 */
function ensureLogin() {
  return auth.ensureLogin().catch((err) => {
    toast(errorText(err) || '登录失败，请稍后重试')
    throw err
  })
}

function confirm(title, content, confirmText) {
  return new Promise((resolve) => {
    wx.showModal({
      title: title || '提示',
      content: content || '',
      confirmText: confirmText || '确定',
      success(res) {
        resolve(!!(res && res.confirm))
      },
      fail() {
        resolve(false)
      },
    })
  })
}

function copy(text, tip) {
  wx.setClipboardData({
    data: String(text || ''),
    success() {
      if (tip) toast(tip)
    },
  })
}

/** 跳转到非 tab 页；栈满等失败时退化为 redirect。 */
function navigateTo(url) {
  wx.navigateTo({
    url,
    fail() {
      wx.redirectTo({ url })
    },
  })
}

/** 取卡 id 的统一顺序：query.cardId → globalData.currentCardId（须在列表里）→ pickDefaultCard(cards)。 */
function resolveCardId(query, cards) {
  const fromQuery = query && query.cardId ? query.cardId : ''
  if (fromQuery) return fromQuery
  const app = typeof getApp === 'function' ? getApp() : null
  const globalId = app && app.globalData ? app.globalData.currentCardId : null
  if (Array.isArray(cards)) {
    if (!cards.length) return ''
    if (globalId && cards.some((c) => String(c.cardId) === String(globalId))) return globalId
    const picked = require('../api/card').pickDefaultCard(cards)
    return picked ? picked.cardId : ''
  }
  return globalId || ''
}

module.exports = { toast, toastError, isNetworkError, errorText, backendMsg, ensureLogin, confirm, copy, navigateTo, resolveCardId }
