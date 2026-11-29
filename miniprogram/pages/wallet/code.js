// U6 动态码（核心页面，参数 cardId）：文档 4.1 U6、4.5.1 六个细节。
//  1. 全屏黑底白码，码区占屏宽 80% 以上（qrSize = windowWidth × 0.84）
//  2. 亮度调到最高，退出恢复原亮度
//  3. 屏幕常亮
//  4. 倒计时环显示剩余秒数，最后 5 秒变红，expireAt 前 2 秒自动请求下一条码，到点无感刷新
//  5. 码下方显示脱敏姓名 + 卡号后 4 位
//  6. 禁止长按保存、禁止分享（wx.hideShareMenu；二维码由 canvas 直接绘制，不落临时图片）
// 卡非有效时接口返回错误码，页面只显示原因、不出示码。
const { getCard, getCardCode, listCards } = require('../../api/card')
const { cardStatusLabel, cardStatusTag, SERVICE_PHONE } = require('../../common/enums')
const { errorText, backendMsg, ensureLogin, navigateTo, resolveCardId } = require('../../common/ui')

const REFRESH_BEFORE_SEC = 2 // expireAt 前 2 秒请求下一条
const RETRY_MS = 3000 // 网络失败每 3 秒重试
const FATAL_SEC = 30 // 连续 30 秒仍失败 → 显示重试按钮
const MAX_TOTAL = 60

// 错误码 → 原因与下一步（文案优先用接口 msg，为空时用这里的指定文案）
const CODE_ERRORS = {
  3004: { title: '请先完成实名认证', action: 'realname', actionText: '去实名' },
  3003: { title: '该卡已过有效期', action: 'renew', actionText: '去续费' },
  3011: { title: '学生证审核中，请稍候', action: 'progress', actionText: '查看进度' },
  4003: { title: '学生证审核未通过，请到订单页选择补差价或退款', action: 'progress', actionText: '去处理' },
  3002: { title: '该卡已冻结，请联系客服', action: 'call', actionText: '联系客服' },
  3014: { title: '该卡已暂停使用，请联系客服', action: 'call', actionText: '联系客服' },
  3012: { title: '该卡已失效，请联系工会经办人或客服', action: 'call', actionText: '联系客服' },
  3013: { title: '该卡已退款', action: 'back', actionText: '返回卡包' },
}

function nowSec() {
  return Math.floor(Date.now() / 1000)
}

// 12 位码文本：去掉非字母数字后按 4 位分组 XXXX XXXX XXXX
function groupCode(code) {
  const s = String(code || '').replace(/[^A-Za-z0-9]/g, '')
  return s.replace(/(.{4})(?=.)/g, '$1 ')
}

Page({
  data: {
    statusBarHeight: 20,
    qrSize: 300,
    loading: true,
    card: null,
    code: null,
    remain: 0,
    total: 30,
    warnAt: 5,
    netError: false,
    fatal: null,
    servicePhone: SERVICE_PHONE,
  },

  onLoad(query) {
    let win = {}
    try {
      win = wx.getWindowInfo() || {}
    } catch (e) {
      win = {}
    }
    const windowWidth = win.windowWidth || 375
    this.queryCardId = (query && query.cardId) || ''
    this.setData({
      statusBarHeight: win.statusBarHeight || 20,
      qrSize: Math.floor(windowWidth * 0.84),
    })
  },

  onShow() {
    this.unloaded = false
    this.setupScreen()
    this.init()
  },

  onHide() {
    this.teardown()
  },

  onUnload() {
    this.teardown()
  },

  // 亮度最高 + 常亮 + 隐藏转发菜单
  setupScreen() {
    this.brightness = null
    wx.getScreenBrightness({
      success: (res) => {
        this.brightness = res.value
      },
      fail: () => {
        this.brightness = null
      },
    })
    wx.setScreenBrightness({ value: 1, fail: () => {} })
    wx.setKeepScreenOn({ keepScreenOn: true, fail: () => {} })
    wx.hideShareMenu({ menus: ['shareAppMessage', 'shareTimeline'], fail: () => {} })
  },

  // 离开页面：恢复亮度（取不到原亮度时恢复 0.5）、关闭常亮、清定时器
  teardown() {
    this.unloaded = true
    this.stopTicker()
    if (this.retryTimer) {
      clearTimeout(this.retryTimer)
      this.retryTimer = null
    }
    wx.setKeepScreenOn({ keepScreenOn: false, fail: () => {} })
    const value = this.brightness === null || this.brightness === undefined ? 0.5 : this.brightness
    wx.setScreenBrightness({ value, fail: () => {} })
  },

  // 取卡：query.cardId → globalData.currentCardId → pickDefaultCard(listCards())
  init() {
    this.hasCode = false
    this.expireAt = 0
    this.failSince = 0
    this.inFlight = false
    this.setData({ loading: true, fatal: null, netError: false, code: null, card: null, remain: 0 })
    ensureLogin()
      .then(() => {
        if (this.queryCardId) return this.queryCardId
        return listCards().then((cards) => resolveCardId({}, cards))
      })
      .then((cardId) => {
        if (!cardId) {
          this.setFatal({ title: '暂无卡片', desc: '请先购卡或用兑换码激活', action: 'buy', actionText: '去购卡' })
          return null
        }
        this.cardId = cardId
        return this.loadCard().catch(() => null)
      })
      .then(() => {
        if (!this.cardId) return
        this.startTicker()
        return this.fetchCode()
      })
      .catch((err) => {
        this.setFatal({ title: errorText(err), action: 'back', actionText: '返回卡包' })
      })
  },

  // 卡信息：状态标签 + 产品名 + 有效期（失败不阻断出码）
  loadCard() {
    return getCard(this.cardId).then((card) => {
      if (this.unloaded) return
      const c = card || {}
      let productName = c.productName || ''
      if (!productName) {
        listCards()
          .then((cards) => {
            const mine = cards.find((x) => String(x.cardId) === String(this.cardId))
            if (mine && mine.productName && !this.unloaded) this.setData({ 'card.productName': mine.productName })
          })
          .catch(() => {})
      }
      this.setData({
        card: {
          productName,
          statusLabel: cardStatusLabel(c.status, c.verifyStatus),
          statusTag: cardStatusTag(c.status, c.verifyStatus),
          expireDate: c.expireDate || '',
          holderMask: c.holderMask || '',
        },
      })
    })
  },

  setFatal(fatal) {
    this.stopTicker()
    this.setData({ loading: false, fatal, code: null, netError: false })
  },

  // 取码（同一时刻只允许一个请求在途，避免限流被自己打满）
  fetchCode() {
    if (this.inFlight || this.unloaded || !this.cardId) return Promise.resolve()
    if (this.retryTimer) {
      clearTimeout(this.retryTimer)
      this.retryTimer = null
    }
    this.inFlight = true
    return getCardCode(this.cardId).then(
      (data) => {
        this.inFlight = false
        if (this.unloaded) return
        const d = data || {}
        const expireAt = Number(d.expireAt) || 0
        const now = nowSec()
        const remain = expireAt ? expireAt - now : 30
        // total 取首个码的 expireAt − now（向上取整），之后沿用；remain 以接口 expireAt 为准
        const total = this.hasCode ? this.data.total : Math.max(1, Math.min(MAX_TOTAL, Math.ceil(remain)))
        this.hasCode = true
        this.expireAt = expireAt
        this.failSince = 0
        this.setData({
          loading: false,
          netError: false,
          fatal: null,
          remain: Math.max(0, remain),
          total,
          code: {
            qrValue: (d.cardNo || '') + '|' + String(d.dynamicCode || ''),
            codeText: groupCode(d.dynamicCode),
            holderMask: d.holderMask || '',
            cardNoTail: d.cardNoTail || (d.cardNo ? String(d.cardNo).slice(-4) : ''),
            expireDate: d.expireDate || (this.data.card && this.data.card.expireDate) || '',
          },
        })
      },
      (err) => {
        this.inFlight = false
        if (this.unloaded) return
        if (err && (err.code === -1 || err.code === -2)) {
          this.onNetError()
          return
        }
        this.setCodeError(err)
      },
    )
  },

  // 网络失败：保留旧码 + 角落红字「网络异常」，每 3 秒重试；连续 30 秒仍失败 → 隐藏旧码，显示重试按钮
  onNetError() {
    if (!this.failSince) this.failSince = nowSec()
    const elapsed = nowSec() - this.failSince
    this.setData({ loading: false })
    if (elapsed >= FATAL_SEC) {
      this.setFatal({ title: '网络异常，请检查网络后重试', action: 'reload', actionText: '重新加载' })
      return
    }
    this.setData({ netError: true })
    if (!this.retryTimer) {
      this.retryTimer = setTimeout(() => {
        this.retryTimer = null
        this.fetchCode()
      }, RETRY_MS)
    }
  },

  // 卡非有效：只显示原因，不出示码
  setCodeError(err) {
    const code = err && err.code
    if (code === 2002) {
      wx.showToast({ title: backendMsg(err) || '无权限', icon: 'none' })
      setTimeout(() => this.goBack(), 800)
      return
    }
    const spec = CODE_ERRORS[code] || { title: '暂时无法出示动态码', action: 'back', actionText: '返回卡包' }
    // 文案优先用接口 msg，为空时用指定文案（附录 A）
    const title = backendMsg(err) || spec.title
    this.setFatal({ title, desc: '', action: spec.action, actionText: spec.actionText })
  },

  startTicker() {
    this.stopTicker()
    this.ticker = setInterval(() => this.tick(), 1000)
  },

  stopTicker() {
    if (this.ticker) {
      clearInterval(this.ticker)
      this.ticker = null
    }
  },

  tick() {
    if (this.unloaded || !this.hasCode || this.data.fatal) return
    const remain = this.expireAt ? this.expireAt - nowSec() : this.data.remain - 1
    this.setData({ remain: Math.max(0, remain) })
    if (remain <= REFRESH_BEFORE_SEC && !this.inFlight && !this.data.netError) this.fetchCode()
  },

  onFatalAction() {
    const fatal = this.data.fatal
    if (!fatal) return
    switch (fatal.action) {
      case 'realname':
        return navigateTo('/pages/realname/index?cardId=' + this.cardId)
      case 'renew':
        return navigateTo('/pages/renew/index?cardId=' + this.cardId)
      case 'progress':
        return navigateTo('/pages/order/list?status=pending')
      case 'call':
        return wx.makePhoneCall({ phoneNumber: SERVICE_PHONE, fail: () => {} })
      case 'buy':
        return wx.switchTab({ url: '/pages/product/detail' })
      case 'reload':
        return this.init()
      case 'back':
      default:
        return this.goBack()
    }
  },

  goBack() {
    const pages = getCurrentPages()
    if (pages && pages.length > 1) wx.navigateBack()
    else wx.switchTab({ url: '/pages/wallet/index' })
  },

  // 阻断长按（不允许长按保存）
  noop() {},
})
