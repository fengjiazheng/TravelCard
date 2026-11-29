// U14 我的订单（navigateTo，参数 status 可省）：文档 4.1 U14。
// 筛选 全部 / 待实名 / 待处理 / 已退款 → status = all / pending_realname / pending / refunded；
// 操作按钮按接口返回的 actions[{key, label}] 渲染，前端不判断状态，按 key 分发（未知 key 按 label 文本兜底）。
const { getOrders, getOrder, refundApply, diffPay } = require('../../api/order')
const { payOrder, pollOrder } = require('../../api/pay')
const { cardStatusLabel, cardStatusTag, REFUND_TYPE_NAMES, REFUND_STATUS_NAMES, enumName } = require('../../common/enums')
const { requestSubscribe } = require('../../common/subscribe')
const { toast, errorText, ensureLogin, confirm, copy, navigateTo } = require('../../common/ui')
const { formatMoney, formatDateTime, maskCardNo } = require('../../utils/format')
const { monthDayText } = require('../../common/date')

const TABS = [
  { key: 'all', label: '全部' },
  { key: 'pending_realname', label: '待实名' },
  { key: 'pending', label: '待处理' },
  { key: 'refunded', label: '已退款' },
]
const PAGE_SIZE = 20
const REASON_MIN = 5
const REASON_MAX = 200

function statusInfo(item) {
  const label = item.statusName || item.cardStatusName || cardStatusLabel(item.cardStatus, item.verifyStatus)
  let tag = cardStatusTag(item.cardStatus, item.verifyStatus)
  if (/退款|驳回/.test(label)) tag = 'tag-red'
  return { label, tag }
}

function decorate(item, index) {
  const info = statusInfo(item)
  const cards = Array.isArray(item.cards) ? item.cards : []
  const actions = (Array.isArray(item.actions) ? item.actions : [])
    .filter((a) => a && a.label)
    .map((a, i) => ({ idx: i, key: a.key || '', label: a.label, primary: a.key === 'realname' || a.key === 'diff_pay' }))
  const rejected = info.label === '审核不通过'
  let deadlineText = ''
  if (item.deadline) {
    // 截止日期统一写成「2 月 25 日」（跨年带年份），和卡包、学生证页一致
    const day = monthDayText(item.deadline) || formatDateTime(item.deadline)
    if (rejected) deadlineText = '请在 ' + day + '前选择补差价或退款，逾期自动全额退款'
    else deadlineText = '请在 ' + day + '前处理'
  }
  return {
    index,
    orderNo: item.orderNo || '',
    createTimeText: item.createTime ? formatDateTime(item.createTime) : '',
    productName: item.productName || '',
    qty: item.qty || 1,
    payAmountText: item.payAmount !== undefined && item.payAmount !== null ? formatMoney(item.payAmount) : '',
    statusText: info.label,
    statusTag: info.tag,
    rejected,
    deadlineText,
    cardId: item.cardId !== undefined && item.cardId !== null ? item.cardId : cards.length ? cards[0].cardId : '',
    actions,
  }
}

Page({
  data: {
    tabs: TABS,
    status: 'all',
    list: [],
    total: 0,
    pageNo: 1,
    hasMore: false,
    loading: false,
    loadingMore: false,
    loaded: false,
    expanded: {},
    busy: {},
    refundSheet: { show: false, orderNo: '', reason: '', submitting: false },
    reasonMin: REASON_MIN,
    reasonMax: REASON_MAX,
  },

  onLoad(query) {
    const st = query && query.status
    if (TABS.some((t) => t.key === st)) this.setData({ status: st })
    ensureLogin()
      .then(() => this.load(true))
      .catch(() => {
        this.setData({ loaded: true })
      })
  },

  onPullDownRefresh() {
    this.load(true, () => wx.stopPullDownRefresh())
  },

  onReachBottom() {
    if (!this.data.hasMore || this.data.loading || this.data.loadingMore) return
    this.load(false)
  },

  onTab(e) {
    const key = e.currentTarget.dataset.key
    if (!key || key === this.data.status) return
    this.setData({ status: key, list: [], total: 0, pageNo: 1, hasMore: false, expanded: {} })
    this.load(true)
  },

  load(reset, done) {
    const finish = () => {
      if (typeof done === 'function') done()
    }
    const pageNo = reset ? 1 : this.data.pageNo + 1
    this.setData(reset ? { loading: true } : { loadingMore: true })
    getOrders({ status: this.data.status, pageNo, pageSize: PAGE_SIZE })
      .then((res) => {
        const raw = res.list || []
        const base = reset ? 0 : this.data.list.length
        const items = raw.map((item, i) => decorate(item, base + i))
        const list = reset ? items : this.data.list.concat(items)
        const total = typeof res.total === 'number' ? res.total : list.length
        this.setData({
          list,
          total,
          pageNo,
          hasMore: list.length < total && items.length > 0,
          loading: false,
          loadingMore: false,
          loaded: true,
        })
        finish()
      })
      .catch((err) => {
        this.setData({ loading: false, loadingMore: false, loaded: true })
        toast(errorText(err))
        finish()
      })
  },

  goBuy() {
    wx.switchTab({ url: '/pages/product/detail' })
  },

  copyOrderNo(e) {
    const orderNo = e.currentTarget.dataset.orderno
    if (orderNo) copy(orderNo, '订单号已复制')
  },

  noop() {},

  // 取卡 id：列表项有 cardId / cards[0].cardId 直接用，否则查订单详情
  resolveCardId(item) {
    if (item.cardId !== '' && item.cardId !== undefined && item.cardId !== null) return Promise.resolve(item.cardId)
    return getOrder(item.orderNo).then((order) => {
      const cards = (order && Array.isArray(order.cards) && order.cards) || []
      if (cards.length && cards[0].cardId !== undefined) return cards[0].cardId
      throw Object.assign(new Error('该订单下暂无卡'), { code: -1 })
    })
  },

  onAction(e) {
    const key = e.currentTarget.dataset.key || ''
    const label = e.currentTarget.dataset.label || ''
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.list[index]
    if (!item) return
    switch (key) {
      case 'realname':
        return this.goRealname(item)
      case 'refund':
        return this.openRefund(item)
      case 'diff_pay':
        return this.diffPay(item, label)
      case 'view_card':
        return this.viewCard(item)
      case 'renew':
        return this.goRenew(item)
      case 'view_progress':
      case 'refund_detail':
        return this.toggleProgress(item, key)
      default:
        return this.fallbackAction(item, label)
    }
  },

  // 未知 key：按 label 文本兜底匹配
  fallbackAction(item, label) {
    const text = String(label || '')
    if (!text) {
      toast('功能开发中')
      return
    }
    if (text.indexOf('实名') >= 0) return this.goRealname(item)
    if (text.indexOf('补差价') >= 0) return this.diffPay(item, text)
    if (text.indexOf('进度') >= 0 || text.indexOf('详情') >= 0) return this.toggleProgress(item, 'view_progress')
    if (text.indexOf('退款') >= 0) return this.openRefund(item)
    if (text.indexOf('查看卡') >= 0) return this.viewCard(item)
    if (text.indexOf('续费') >= 0) return this.goRenew(item)
    toast(text)
  },

  goRealname(item) {
    this.resolveCardId(item)
      .then((cardId) => navigateTo('/pages/realname/index?cardId=' + cardId + '&orderNo=' + item.orderNo))
      .catch((err) => toast(errorText(err)))
  },

  openRefund(item) {
    this.setData({ refundSheet: { show: true, orderNo: item.orderNo, reason: '', submitting: false } })
  },

  closeRefund() {
    if (this.data.refundSheet.submitting) return
    this.setData({ refundSheet: { show: false, orderNo: '', reason: '', submitting: false } })
  },

  onReasonInput(e) {
    const sheet = this.data.refundSheet
    this.setData({ refundSheet: { show: sheet.show, orderNo: sheet.orderNo, reason: e.detail.value, submitting: sheet.submitting } })
  },

  submitRefund() {
    const sheet = this.data.refundSheet
    const reason = (sheet.reason || '').trim()
    if (reason.length < REASON_MIN || reason.length > REASON_MAX) {
      toast('请填写 5~200 字的退款原因')
      return
    }
    if (sheet.submitting) return
    this.setData({ 'refundSheet.submitting': true })
    refundApply(sheet.orderNo, reason)
      .then(() => {
        toast('退款申请已受理')
        this.setData({ refundSheet: { show: false, orderNo: '', reason: '', submitting: false } })
        this.load(true)
      })
      .catch((err) => {
        this.setData({ 'refundSheet.submitting': false })
        if (err && err.code === 5004) {
          this.setData({ refundSheet: { show: false, orderNo: '', reason: '', submitting: false } })
          toast('该订单不支持退款，如有疑问请联系客服')
          return
        }
        if (err && err.code === 5005) {
          this.setData({ refundSheet: { show: false, orderNo: '', reason: '', submitting: false } })
          this.load(true)
          return
        }
        toast(errorText(err))
      })
  },

  // 补差价：生成新订单 → 支付 → 轮询至已支付
  diffPay(item, label) {
    const amount = (/\d+(\.\d+)?/.exec(label) || [''])[0]
    const amountText = amount ? '¥' + (amount.indexOf('.') >= 0 ? amount : amount + '.00') : '¥49.00'
    confirm('补差价', '补 ' + amountText + ' 转为市民卡，支付后立即激活，有效期从支付日算起')
      .then((ok) => {
        if (!ok) return null
        return ensureLogin()
          .then(() => requestSubscribe('purchase').catch(() => false))
          .then(() => diffPay(item.orderNo))
          .then((res) => {
            const orderNo = res && res.orderNo
            if (!orderNo) throw Object.assign(new Error('补差价下单失败'), { code: -1 })
            return payOrder(orderNo, { allowMock: true }).then(() =>
              pollOrder(orderNo, { isDone: (o) => o && Number(o.status) === 1, maxTimes: 8 }),
            )
          })
          .then(() => {
            toast('补差价成功，卡片已激活')
            this.load(true)
          })
      })
      .catch((err) => {
        if (err && err.cancelled) return
        toast(errorText(err))
      })
  },

  viewCard(item) {
    this.resolveCardId(item)
      .then((cardId) => {
        const app = getApp()
        if (app && app.globalData) app.globalData.currentCardId = cardId
        wx.switchTab({ url: '/pages/wallet/index' })
      })
      .catch((err) => toast(errorText(err)))
  },

  goRenew(item) {
    this.resolveCardId(item)
      .then((cardId) => navigateTo('/pages/renew/index?cardId=' + cardId))
      .catch((err) => toast(errorText(err)))
  },

  // 查看进度 / 退款详情：页内展开订单详情
  toggleProgress(item, key) {
    const expanded = this.data.expanded
    const current = expanded[item.orderNo]
    if (current && !current.loading) {
      const next = {}
      Object.keys(expanded).forEach((k) => {
        if (k !== item.orderNo) next[k] = expanded[k]
      })
      this.setData({ expanded: next })
      return
    }
    const patch = {}
    patch['expanded.' + item.orderNo] = { loading: true, refund: false }
    this.setData(patch)
    getOrder(item.orderNo)
      .then((order) => {
        const refund = (order && order.refund) || {}
        const hasRefund = Number(refund.status) > 0 || Number(refund.type) > 0
        const cards = (Array.isArray(order.cards) ? order.cards : []).map((c, i) => ({
          idx: i,
          cardNoText: maskCardNo(c.cardNo),
          statusText: cardStatusLabel(c.status, c.verifyStatus),
        }))
        const info = {
          loading: false,
          submitTime: order.createTime ? formatDateTime(order.createTime) : item.createTimeText,
          reviewing: item.statusText === '审核中' && key !== 'refund_detail',
          refund: hasRefund || key === 'refund_detail' || /退款/.test(item.statusText),
          refundType: enumName(REFUND_TYPE_NAMES, refund.type, '无'),
          refundStatus: enumName(REFUND_STATUS_NAMES, refund.status, '无'),
          refundAmount: refund.amount !== undefined && refund.amount !== null ? formatMoney(refund.amount) : '',
          refundReason: refund.reason || (refund.rejectReason || ''),
          refundTime: refund.finishTime ? formatDateTime(refund.finishTime) : '',
          cards,
          payAmount: order.payAmount !== undefined && order.payAmount !== null ? formatMoney(order.payAmount) : item.payAmountText,
        }
        const p = {}
        p['expanded.' + item.orderNo] = info
        this.setData(p)
      })
      .catch((err) => {
        const p = {}
        p['expanded.' + item.orderNo] = { loading: false, error: errorText(err), refund: false }
        this.setData(p)
      })
  },
})
