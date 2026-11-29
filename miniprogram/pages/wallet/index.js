// U5 我的卡包（tab 页）：文档 4.1 U5。卡面（可左右滑）+ 状态行 + 行式信息 + 主按钮「出示动态码」+ 次要动作。
// 取卡顺序：globalData.currentCardId（且在列表里）→ pickDefaultCard(cards)；切换卡时写回 globalData。
const { listCards, getCard, pickDefaultCard } = require('../../api/card')
const { cardStatusLabel, cardStatusTag, CARD_STATUS, SERVICE_PHONE } = require('../../common/enums')
const { limitText } = require('../../common/benefit')
const { toast, errorText, ensureLogin, navigateTo } = require('../../common/ui')
const { maskCardNo } = require('../../utils/format')
const { monthDayText } = require('../../common/date')

function actionsFor(status, detail) {
  const d = detail || {}
  const list = []
  const push = (key, text, type) => list.push({ idx: list.length, key, text, type })
  if (status === CARD_STATUS.ACTIVE) {
    push('code', '出示动态码', 'primary')
    if (d.canRenew !== false) push('renew', '续费', 'ghost')
  } else if (status === CARD_STATUS.PENDING_REALNAME) {
    push('realname', '去实名', 'primary')
  } else if (status === CARD_STATUS.REVIEWING) {
    push('progress', '查看审核', 'primary')
    if (Number(d.verifyStatus) === 2) push('progress', '补差价或退款', 'ghost')
  } else if (status === CARD_STATUS.FROZEN) {
    push('call', '联系客服', 'primary')
  } else if (status === CARD_STATUS.EXPIRED) {
    if (d.needRealname === false) push('renew', '续费', 'primary')
    else push('realname', '去实名', 'primary')
  }
  push('redeem', '兑换码激活', list.length ? 'ghost' : 'primary')
  return list
}

function dateOnly(v) {
  return v ? String(v).slice(0, 10) : ''
}

Page({
  data: {
    loading: true,
    cards: [],
    index: 0,
    total: 0,
    faceBenefit: '每天各免首道门票 1 次',
    card: null,
    detail: null,
  },

  onShow() {
    this.load()
  },

  onPullDownRefresh() {
    this.load(() => wx.stopPullDownRefresh())
  },

  load(done) {
    const finish = () => {
      if (typeof done === 'function') done()
    }
    ensureLogin()
      .then(() => listCards())
      .then((cards) => {
        const app = getApp()
        const globalId = app && app.globalData ? app.globalData.currentCardId : null
        let index = -1
        if (globalId) index = cards.findIndex((c) => String(c.cardId) === String(globalId))
        if (index < 0) {
          const picked = pickDefaultCard(cards)
          index = picked ? cards.indexOf(picked) : -1
        }
        this.setData({ loading: false, cards, index: index < 0 ? 0 : index, total: cards.length })
        return this.loadDetail()
      })
      .catch((err) => {
        this.setData({ loading: false })
        toast(errorText(err))
      })
      .then(finish)
  },

  currentItem() {
    return this.data.cards[this.data.index] || null
  },

  loadDetail() {
    const item = this.currentItem()
    if (!item) {
      this.setData({ card: null, detail: null })
      return Promise.resolve()
    }
    return getCard(item.cardId)
      .then((detail) => {
        this.setData({ card: this.decorate(item, detail || {}), detail: this.decorateDetail(item, detail || {}) })
      })
      .catch((err) => {
        // 明细失败也先把卡面画出来
        this.setData({ card: this.decorate(item, {}), detail: this.decorateDetail(item, {}) })
        toast(errorText(err))
      })
  },

  decorate(item, detail) {
    const status = Number(item.status)
    const verifyStatus = detail.verifyStatus !== undefined ? detail.verifyStatus : item.verifyStatus
    const label = cardStatusLabel(status, verifyStatus)
    const tag = cardStatusTag(status, verifyStatus)
    let note = ''
    let noteDanger = false
    if (status === CARD_STATUS.PENDING_REALNAME) {
      const date = monthDayText(detail.realnameDeadline)
      note = date ? '请在 ' + date + '前完成实名，逾期自动全额退款' : '请在 90 天内完成实名，逾期自动全额退款'
    } else if (status === CARD_STATUS.REVIEWING && Number(verifyStatus) === 2) {
      const date = monthDayText(detail.studentDeadline || detail.deadline)
      note = date ? '请在 ' + date + '前选择补差价或退款，逾期自动全额退款' : '请在 7 天内选择补差价或退款，逾期自动全额退款'
      noteDanger = true
    } else if (status === CARD_STATUS.REFUNDED) {
      note = '这张卡已退款'
    } else if (status === CARD_STATUS.VOID) {
      note = '这张卡已失效'
    } else if (status === CARD_STATUS.FROZEN) {
      note = '这张卡已冻结，请联系客服 ' + SERVICE_PHONE
    }
    const actions = actionsFor(status, detail)
    return {
      cardId: item.cardId,
      status,
      statusLabel: label,
      statusTag: tag,
      note,
      noteDanger,
      cardNoTail: maskCardNo(item.cardNo),
      holderMask: item.holderMask || '',
      startDate: dateOnly(item.startDate),
      expireDate: dateOnly(item.expireDate),
      // 主按钮固定在底部操作栏（到门口一屏内就能点到），其余动作排在内容后面
      primaryAction: actions.find((a) => a.type === 'primary') || null,
      actions,
    }
  },

  decorateDetail(item, detail) {
    const benefits = Array.isArray(detail.benefits) ? detail.benefits : []
    const first = benefits[0] || {}
    const perDay = limitText(first.limitPerDay)
    const merchantCount = benefits.length
    if (merchantCount) this.setData({ faceBenefit: merchantCount + ' 家景区，每天各免首道门票 ' + (perDay === '不限' ? '不限次' : perDay) })
    return {
      verifyCount: detail.verifyCount !== undefined ? detail.verifyCount : item.verifyCount !== undefined ? item.verifyCount : 0,
      merchantCount,
      perDay: '每家每天 ' + perDay,
    }
  },

  // 左右滑动切换卡（只响应手势；setData 改 current 触发的 change 其 source 为空）
  onSwiperChange(e) {
    const source = e.detail.source
    if (source !== undefined && source !== 'touch') return
    const current = Number(e.detail.current)
    if (isNaN(current) || current === this.data.index) return
    this.switchCard(current - this.data.index)
  },

  switchCard(delta) {
    const next = this.data.index + delta
    if (next < 0 || next >= this.data.total) return
    this.setData({ index: next })
    this.rememberCurrent()
    this.loadDetail()
  },

  prevCard() {
    this.switchCard(-1)
  },

  nextCard() {
    this.switchCard(1)
  },

  rememberCurrent() {
    const item = this.currentItem()
    const app = getApp()
    if (item && app && app.globalData) app.globalData.currentCardId = item.cardId
  },

  onAction(e) {
    const key = e.currentTarget.dataset.key
    const cardId = this.data.card ? this.data.card.cardId : ''
    switch (key) {
      case 'code':
        return navigateTo('/pages/wallet/code?cardId=' + cardId)
      case 'realname':
        return navigateTo('/pages/realname/index?cardId=' + cardId)
      case 'renew':
        return navigateTo('/pages/renew/index?cardId=' + cardId)
      case 'progress':
        return navigateTo('/pages/order/list?status=pending')
      case 'redeem':
        return navigateTo('/pages/redeem/index')
      case 'call':
        return wx.makePhoneCall({ phoneNumber: SERVICE_PHONE, fail: () => {} })
      default:
        return undefined
    }
  },

  goBuy() {
    wx.switchTab({ url: '/pages/product/detail' })
  },

  goRedeem() {
    navigateTo('/pages/redeem/index')
  },
})
