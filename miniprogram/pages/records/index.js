// U9 核销记录（参数 cardId 可省）：文档 4.1 U9。统计条（累计核销 / 已游景区 / 本年剩余）+ 记录列表（不展示金额）。
// 顶部显示当前卡（产品名、卡号后 4 位），多卡时可用 picker 切换。
const { listCards, getCardRecords } = require('../../api/card')
const { VERIFY_TYPE_NAMES, RECORD_STATUS_NAMES, enumName } = require('../../common/enums')
const { toast, errorText, ensureLogin, resolveCardId } = require('../../common/ui')
const { formatDateTime, maskCardNo } = require('../../utils/format')

const PAGE_SIZE = 20

function decorate(r, i) {
  const status = Number(r.status)
  return {
    idx: i,
    merchantName: r.merchantName || '',
    timeText: r.verifyTime ? formatDateTime(r.verifyTime) : '',
    typeText: enumName(VERIFY_TYPE_NAMES, r.verifyType, '—'),
    statusText: enumName(RECORD_STATUS_NAMES, r.status, '—'),
    cancelled: status === 2,
    initial: (r.merchantName || '').charAt(0),
  }
}

Page({
  data: {
    loading: true,
    cards: [],
    cardNames: [],
    cardIndex: 0,
    current: null,
    summary: null,
    list: [],
    pageNo: 1,
    hasMore: false,
    loadingMore: false,
    loaded: false,
  },

  onLoad(query) {
    this.queryCardId = (query && query.cardId) || ''
    this.setData({ loading: true })
    ensureLogin()
      .then(() => listCards())
      .then((cards) => {
        const cardId = resolveCardId(this.queryCardId ? { cardId: this.queryCardId } : {}, cards)
        const index = Math.max(0, cards.findIndex((c) => String(c.cardId) === String(cardId)))
        this.setData({
          cards,
          cardNames: cards.map((c) => (c.productName || '阳泉文旅卡') + ' ' + maskCardNo(c.cardNo)),
          cardIndex: cards.length ? index : -1,
        })
        if (!cards.length) {
          this.setData({ loading: false, loaded: true, current: null, summary: null, list: [] })
          return null
        }
        return this.select(index)
      })
      .catch((err) => {
        this.setData({ loading: false, loaded: true })
        toast(errorText(err))
      })
  },

  onReachBottom() {
    if (!this.data.hasMore || this.data.loading || this.data.loadingMore) return
    this.load(false)
  },

  select(index) {
    const item = this.data.cards[index]
    if (!item) return Promise.resolve()
    this.cardId = item.cardId
    this.setData({
      cardIndex: index,
      current: {
        cardId: item.cardId,
        productName: item.productName || '阳泉文旅权益年卡',
        cardNoText: maskCardNo(item.cardNo),
      },
      list: [],
      pageNo: 1,
      hasMore: false,
      summary: null,
    })
    return this.load(true)
  },

  onCardChange(e) {
    const index = Number(e.detail.value)
    if (isNaN(index) || index === this.data.cardIndex) return
    this.select(index)
  },

  load(reset) {
    if (!this.cardId) return Promise.resolve()
    const pageNo = reset ? 1 : this.data.pageNo + 1
    this.setData(reset ? { loading: true } : { loadingMore: true })
    return getCardRecords(this.cardId, { pageNo, pageSize: PAGE_SIZE })
      .then((res) => {
        const raw = res.list || []
        const base = reset ? 0 : this.data.list.length
        const items = raw.map((r, i) => decorate(r, base + i))
        const list = reset ? items : this.data.list.concat(items)
        const s = res.summary || {}
        const patch = {
          list,
          pageNo,
          hasMore: list.length < res.total && items.length > 0,
          loading: false,
          loadingMore: false,
          loaded: true,
        }
        if (reset) {
          patch.summary = {
            totalCount: s.totalCount !== undefined && s.totalCount !== null ? s.totalCount : 0,
            merchantCount: s.merchantCount !== undefined && s.merchantCount !== null ? s.merchantCount : 0,
            remainThisYear: s.remainThisYear === undefined || s.remainThisYear === null ? '不限' : s.remainThisYear,
          }
        }
        this.setData(patch)
      })
      .catch((err) => {
        this.setData({ loading: false, loadingMore: false, loaded: true })
        toast(errorText(err))
      })
  },

  goScenic() {
    wx.switchTab({ url: '/pages/scenic/list' })
  },

  goWallet() {
    wx.switchTab({ url: '/pages/wallet/index' })
  },
})
