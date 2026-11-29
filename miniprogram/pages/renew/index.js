// U11 续费（参数 cardId）：文档 4.1 U11、5.7。
// 仅「有效 / 已过期」且已实名的卡可续费；续费价 = 市民价（GET /products/{id} 的 channelType=2）；
// 流程：renewCard → payOrder（后端未接微信支付时开发环境自动模拟支付）→ pollOrder（isDone: 已支付）→ 校验 expireDate 是否变化 → 回卡包。
const { listCards, getCard, renewCard } = require('../../api/card')
const { getProduct, getProducts } = require('../../api/product')
const { payOrder, pollOrder } = require('../../api/pay')
const { priceOfChannel } = require('../../common/price')
const { CARD_STATUS } = require('../../common/enums')
const { addDays, todayStr, isBeforeToday } = require('../../common/date')
const { requestSubscribe } = require('../../common/subscribe')
const { toast, errorText, backendMsg, ensureLogin, resolveCardId } = require('../../common/ui')
const { formatMoney } = require('../../utils/format')

Page({
  data: {
    loading: true,
    error: false,
    card: null,
    priceText: '',
    openDateText: '',
    previewText: '',
    canRenew: true,
    renewing: false,
  },

  onLoad(query) {
    this.queryCardId = (query && query.cardId) || ''
    this.load()
  },

  load() {
    this.setData({ loading: true, error: false })
    ensureLogin()
      .then(() => {
        if (this.queryCardId) return this.queryCardId
        return listCards().then((cards) => resolveCardId({}, cards))
      })
      .then((cardId) => {
        if (!cardId) {
          this.setData({ loading: false, card: null })
          return null
        }
        this.cardId = cardId
        return getCard(cardId).then((card) => this.setCard(card || {}))
      })
      .catch((err) => {
        this.setData({ loading: false, error: true })
        toast(errorText(err))
      })
  },

  onRetry() {
    this.load()
  },

  // 取续费价：优先 getProduct(card.productId)，取不到时用 getProducts() 第一个产品
  loadPrice(product) {
    if (product) return Promise.resolve(product)
    if (this.productId) return getProduct(this.productId).catch(() => null)
    return getProducts()
      .then((list) => (list && list.length ? list[0] : null))
      .catch(() => null)
  },

  setCard(card) {
    const status = Number(card.status)
    const expireDate = card.expireDate || ''
    const expired = status === CARD_STATUS.EXPIRED || (expireDate ? isBeforeToday(expireDate) : false)
    const canRenew = card.canRenew !== false
    this.productId = card.productId
    // 续费后有效期（预计）：未过期 → 原到期日 + 365 天；已过期 → 今天 + 364 天（按当天估算）
    const preview = expired ? addDays(todayStr(), 364) : expireDate ? addDays(expireDate, 365) : ''
    this.setData({
      loading: false,
      canRenew,
      card: {
        productName: card.productName || '阳泉文旅权益年卡',
        cardNo: card.cardNo || '',
        expireDate,
        expired,
      },
      openDateText: expireDate ? addDays(expireDate, -30) : '',
      previewText: preview,
    })
    return this.loadPrice(null).then((product) => {
      const rule = product ? priceOfChannel(Array.isArray(product.prices) ? product.prices : [], 2) : null
      this.setData({ priceText: rule ? formatMoney(rule.price) : '' })
    })
  },

  goBuy() {
    wx.switchTab({ url: '/pages/product/detail' })
  },

  // 「一键续费」
  renew() {
    if (this.data.renewing || this.data.loading) return
    if (!this.data.canRenew) {
      toast('该卡不可续费')
      return
    }
    this.setData({ renewing: true })
    ensureLogin()
      .then(() => {
        requestSubscribe('renew').catch(() => false)
        return renewCard(this.cardId)
      })
      .then((res) => {
        const orderNo = res && res.orderNo
        if (!orderNo) throw Object.assign(new Error('续费下单失败，请重试'), { code: -1 })
        this.previewExpireDate = (res && res.previewExpireDate) || this.data.previewText
        return payOrder(orderNo, { allowMock: true })
          .then(() => pollOrder(orderNo, { isDone: (o) => o && Number(o.status) === 1, maxTimes: 8 }))
      })
      .then(() => this.checkResult())
      .catch((err) => this.onRenewError(err))
  },

  // 支付成功后校验：expireDate 变化则按成功处理，否则提示「续期处理中」
  checkResult() {
    const before = this.data.card ? this.data.card.expireDate : ''
    return getCard(this.cardId)
      .then((card) => {
        const after = (card && card.expireDate) || ''
        if (after && after !== before) {
          toast('续费成功，有效期至 ' + after)
        } else {
          wx.showModal({
            title: '支付成功，正在续期',
            content: '几分钟后会自动完成，可在卡包查看',
            showCancel: false,
          })
        }
      })
      .catch(() => {
        wx.showModal({
          title: '支付成功，正在续期',
          content: '几分钟后会自动完成，可在卡包查看',
          showCancel: false,
        })
      })
      .then(() => {
        this.setData({ renewing: false })
        const app = getApp()
        if (app && app.globalData) app.globalData.currentCardId = this.cardId
        wx.switchTab({ url: '/pages/wallet/index' })
      })
  },

  onRenewError(err) {
    this.setData({ renewing: false })
    if (err && err.cancelled) return // 用户取消：停留本页，恢复按钮
    if (err && err.code === 1001) {
      toast(backendMsg(err) || '该卡不可续费')
      this.load()
      return
    }
    if (err && err.code === 5002) {
      toast('该卡种已售罄，请稍后再试')
      return
    }
    toast(errorText(err))
  },
})
