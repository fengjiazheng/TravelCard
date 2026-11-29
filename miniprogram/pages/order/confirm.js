// U3 确认订单（navigateTo，参数 productId、priceRuleId、channelType）：文档 4.1 U3。
// 必选勾选「卡开出后不支持退款」后才能发起支付（必测用例 #2 前端拦截）；
// 流程：createOrder → payOrder（后端未接微信支付时开发环境自动模拟支付）→ pollOrderCards（每秒一次、最多 8 次）→ U4 / U14。
const { getProduct } = require('../../api/product')
const { createOrder } = require('../../api/order')
const { payOrder, pollOrderCards } = require('../../api/pay')
const { findPriceRule, calcPayAmount, priceRuleIdOf } = require('../../common/price')
const { CHANNEL_TYPE_NAMES } = require('../../common/enums')
const { DEFAULT_REFUND_RULE_TEXT, USER_AGREEMENT, REFUND_RULES } = require('../../common/agreements')
const { requestSubscribe } = require('../../common/subscribe')
const { toast, errorText, backendMsg, ensureLogin } = require('../../common/ui')
const { formatMoney } = require('../../utils/format')

const MAX_QTY = 2

Page({
  data: {
    productId: '',
    priceRuleId: '',
    channelType: 2,
    channelName: '市民',
    loading: true,
    error: false,
    product: null,
    rule: null,
    unitPrice: '',
    payAmount: '',
    qty: 1,
    invoiceType: 'personal',
    invoiceTitle: '',
    invoiceTaxNo: '',
    invoiceOpen: false,
    refundRuleText: DEFAULT_REFUND_RULE_TEXT,
    agreed: false,
    paying: false,
    polling: false,
    pollText: '',
    lastOrderNo: '',
    popup: '',
    agreements: { user: USER_AGREEMENT, refund: REFUND_RULES },
  },

  onLoad(query) {
    const q = query || {}
    const channelType = Number(q.channelType) === 3 ? 3 : 2
    this.setData({
      productId: q.productId || '',
      priceRuleId: q.priceRuleId === undefined ? '' : String(q.priceRuleId),
      channelType,
      channelName: CHANNEL_TYPE_NAMES[channelType],
    })
    this.load()
  },

  load() {
    this.setData({ loading: true, error: false })
    return getProduct(this.data.productId)
      .then((p) => {
        const prices = Array.isArray(p.prices) ? p.prices : []
        let rule = findPriceRule(prices, this.data.priceRuleId, this.data.channelType)
        // 文档没写价格规则 id 字段名，findPriceRule 已做兼容；仍找不到则提示并返回
        if (!rule) {
          toast('价格已变更，请返回重新选择')
          setTimeout(() => wx.navigateBack(), 800)
          this.setData({ loading: false })
          return
        }
        if (this.data.priceRuleId === '') this.setData({ priceRuleId: String(priceRuleIdOf(rule)) })
        this.setData({
          loading: false,
          product: {
            id: p.id,
            productName: p.productName || '阳泉文旅权益年卡',
            cover: p.cover || p.imageUrl || '',
            validDays: p.validDays || 365,
          },
          rule: { price: rule.price, soldOut: rule.soldOut === true },
          unitPrice: formatMoney(rule.price),
          refundRuleText: (typeof p.refundRuleText === 'string' && p.refundRuleText.trim()) || DEFAULT_REFUND_RULE_TEXT,
        })
        this.refreshAmount()
      })
      .catch((err) => {
        this.setData({ loading: false })
        if (err && err.code === 1001) {
          toast('该卡种已下架')
          setTimeout(() => wx.navigateBack(), 800)
          return
        }
        this.setData({ error: true })
        toast(errorText(err))
      })
  },

  onRetry() {
    this.load()
  },

  refreshAmount() {
    if (!this.data.rule) return
    this.setData({ payAmount: formatMoney(calcPayAmount(this.data.rule.price, this.data.qty)) })
  },

  decQty() {
    if (this.data.qty <= 1) return
    this.setData({ qty: this.data.qty - 1 })
    this.refreshAmount()
  },

  incQty() {
    if (this.data.qty >= MAX_QTY) return
    this.setData({ qty: this.data.qty + 1 })
    this.refreshAmount()
  },

  // 发票默认收起
  toggleInvoice() {
    this.setData({ invoiceOpen: !this.data.invoiceOpen })
  },

  onInvoiceType(e) {
    this.setData({ invoiceType: e.detail.value === 'company' ? 'company' : 'personal' })
  },

  onInvoiceTitle(e) {
    this.setData({ invoiceTitle: e.detail.value })
  },

  onInvoiceTaxNo(e) {
    this.setData({ invoiceTaxNo: e.detail.value })
  },

  onAgreeChange(e) {
    const values = e.detail.value || []
    this.setData({ agreed: values.indexOf('ok') >= 0 })
  },

  openPopup(e) {
    this.setData({ popup: e.currentTarget.dataset.type || '' })
  },

  closePopup() {
    this.setData({ popup: '' })
  },

  noop() {},

  validateInvoice() {
    if (this.data.invoiceType === 'company') {
      if (!this.data.invoiceTitle.trim()) {
        toast('请填写发票抬头')
        return false
      }
      if (!this.data.invoiceTaxNo.trim()) {
        toast('请填写单位税号')
        return false
      }
    }
    return true
  },

  orderParams() {
    const d = this.data
    const params = { productId: d.productId, priceRuleId: d.priceRuleId, qty: d.qty }
    if (d.invoiceType === 'company') {
      params.invoiceType = 'company'
      params.invoiceTitle = d.invoiceTitle.trim()
      params.invoiceTaxNo = d.invoiceTaxNo.trim()
    } else if (d.invoiceTitle.trim()) {
      params.invoiceType = 'personal'
      params.invoiceTitle = d.invoiceTitle.trim()
    }
    return params
  },

  // 「微信支付」
  pay() {
    if (this.data.paying || this.data.polling) return
    if (!this.data.agreed) {
      toast('请先阅读并同意《用户协议》和《退卡规则》')
      return
    }
    if (!this.validateInvoice()) return
    if (!this.data.rule) return
    if (this.data.rule.soldOut) {
      toast('该卡种已售罄，请选其他卡种')
      return
    }
    this.setData({ paying: true })
    ensureLogin()
      .then(() => {
        // 订阅消息（不等它完成，失败不影响支付）
        requestSubscribe('purchase').catch(() => false)
        return createOrder(this.orderParams())
      })
      .then((res) => {
        const orderNo = res && res.orderNo
        if (!orderNo) throw Object.assign(new Error('下单失败，请重试'), { code: -1 })
        this.setData({ lastOrderNo: orderNo })
        return payOrder(orderNo, { allowMock: true }).then(() => this.waitCards(orderNo))
      })
      .catch((err) => this.onPayError(err))
  },

  // 轮询开卡：每秒一次、最多 8 次
  waitCards(orderNo) {
    this.setData({ polling: true, pollText: '正在开卡…' })
    return pollOrderCards(orderNo, {
      onTick: () => {},
    }).then(
      (order) => {
        this.setData({ polling: false, paying: false })
        const cards = (order && Array.isArray(order.cards) && order.cards) || []
        if (cards.length > 0) {
          // qty=2 时第二张从 U14 / U5 进入实名
          wx.redirectTo({ url: '/pages/realname/index?cardId=' + cards[0].cardId + '&orderNo=' + orderNo })
          return
        }
        this.toOrders()
      },
      () => {
        // 轮询期间网络异常：支付结果以订单为准，进订单列表
        this.setData({ polling: false, paying: false })
        this.toOrders()
      },
    )
  },

  toOrders() {
    wx.showModal({
      title: '支付成功，正在开卡',
      content: '几分钟后卡会自动开出，可在「我的订单」查看',
      showCancel: false,
      complete() {
        wx.redirectTo({ url: '/pages/order/list' })
      },
    })
  },

  onPayError(err) {
    this.setData({ paying: false, polling: false })
    if (err && err.cancelled) return // 用户取消：停留本页，恢复按钮
    const code = err && err.code
    if (code === 4001) {
      toast(backendMsg(err) || '同一证件最多 2 张卡，特殊情况请联系客服')
      return
    }
    if (code === 5002) {
      toast('该卡种已售罄，请选其他卡种')
      return
    }
    if (code === 5001) {
      toast('这个订单已经支付过了')
      wx.redirectTo({ url: '/pages/order/list' })
      return
    }
    if (code === -1 || code === -2) {
      toast('网络异常，请检查网络')
      return
    }
    if (code === undefined || code === null) {
      // wx.requestPayment 的失败（非取消）
      toast('支付失败，请重试')
      return
    }
    toast(errorText(err))
  },
})
