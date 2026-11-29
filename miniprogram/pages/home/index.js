// U1 首页（tab 页）：卡面 + 一个主按钮（随持卡状态变）+ 权益景区两列 + 工会团购入口 + 轮播（DESIGN.md 5 U1）。
// 未登录可浏览（products / merchants 不需要登录态）；主按钮按已登录用户的持卡状态变化，不主动触发登录。
const { getProducts } = require('../../api/product')
const { getMerchants } = require('../../api/merchant')
const { listCards, pickDefaultCard } = require('../../api/card')
const { unionLowestPrice, priceOfChannel, priceRuleIdOf } = require('../../common/price')
const { CARD_STATUS } = require('../../common/enums')
const { benefitTagText } = require('../../common/benefit')
const { toast, ensureLogin, navigateTo } = require('../../common/ui')
const auth = require('../../utils/auth')

const CACHE_KEY = 'yq.homeCache'

// Banner 是「现有内容位配置」：没有接口，用页面内本地配置；放在卡面下方，有内容才显示
const BANNERS = [
  {
    id: 'main',
    title: '一卡在手，畅游阳泉',
    subtitle: '首批拟对接 {n} 家景区，每家每天免首道门票 1 次',
    target: 'product',
  },
  {
    id: 'union',
    title: '工会团购',
    subtitle: '对公转账，支持专票',
    target: 'union',
  },
]

function withProduct(p) {
  if (!p) return null
  const prices = Array.isArray(p.prices) ? p.prices : []
  const citizen = priceOfChannel(prices, 2)
  const student = priceOfChannel(prices, 3)
  const union = unionLowestPrice(prices)
  return {
    id: p.id,
    productName: p.productName || '阳泉文旅权益年卡',
    cover: p.cover || p.imageUrl || '',
    benefitDesc: p.benefitDesc || '',
    validDays: p.validDays || 365,
    prices,
    // 卡面价格：98.00 → 98
    price: citizen ? String(citizen.price).replace(/\.00$/, '') : '',
    citizenRuleId: citizen ? priceRuleIdOf(citizen) : '',
    unionPrice: union ? union.price : '',
    unionNote: union && union.note ? union.note : '工会价',
    studentPrice: student ? student.price : '',
    studentSoldOut: !!(student && student.soldOut === true),
  }
}

function withMerchant(m) {
  return {
    id: m.id,
    name: m.name || '',
    regionName: m.regionName || '',
    benefitText: m.benefitDesc || benefitTagText(m.benefitType) || '',
  }
}

function primaryFor(card) {
  if (!card) return { key: 'buy', text: '立即购卡', cardId: '' }
  const status = Number(card.status)
  const cardId = card.cardId
  if (status === CARD_STATUS.PENDING_REALNAME) return { key: 'realname', text: '去实名', cardId }
  if (status === CARD_STATUS.ACTIVE) return { key: 'code', text: '出示动态码', cardId }
  return { key: 'wallet', text: '去卡包', cardId }
}

Page({
  data: {
    loading: true,
    banners: BANNERS,
    bannerIndex: 0,
    product: null,
    benefitText: '',
    cardNo: '',
    cardLine: '',
    primary: { key: 'buy', text: '立即购卡', cardId: '' },
    merchants: [],
    merchantTotal: 0,
    unionSheet: false,
  },

  onLoad() {
    // 先渲染上次成功数据，再请求
    const cache = wx.getStorageSync(CACHE_KEY)
    if (cache && cache.product !== undefined) {
      this.setData({
        loading: false,
        product: cache.product,
        benefitText: cache.benefitText || '',
        merchants: cache.merchants || [],
        merchantTotal: cache.merchantTotal || 0,
        banners: cache.banners || BANNERS,
      })
    }
    this.loadData()
  },

  onShow() {
    this.loadCardState()
  },

  onPullDownRefresh() {
    this.loadData(() => wx.stopPullDownRefresh())
  },

  // 主按钮随持卡状态变化：只在已登录时查卡，不主动触发登录
  loadCardState() {
    if (!auth.getToken()) {
      this.setData({ cardNo: '', cardLine: '', primary: { key: 'buy', text: '立即购卡', cardId: '' } })
      return
    }
    listCards()
      .then((cards) => {
        if (!cards || !cards.length) {
          this.setData({ cardNo: '', cardLine: '', primary: { key: 'buy', text: '立即购卡', cardId: '' } })
          return
        }
        const app = getApp()
        const globalId = app && app.globalData ? app.globalData.currentCardId : null
        const card = (globalId && cards.find((c) => String(c.cardId) === String(globalId))) || pickDefaultCard(cards)
        const pending = card && Number(card.status) === CARD_STATUS.PENDING_REALNAME
        this.setData({
          cardNo: (card && card.cardNo) || '',
          cardLine: pending ? '实名后起算 365 天' : (card && card.expireDate) || '',
          primary: primaryFor(card),
        })
      })
      .catch(() => {})
  },

  loadData(done) {
    const finish = () => {
      if (typeof done === 'function') done()
    }
    Promise.all([getProducts(), getMerchants()])
      .then((result) => {
        const products = result[0] || []
        const merchants = result[1] || { list: [], regions: [] }
        const first = products.length ? products[0] : null
        const product = withProduct(first)
        const list = (merchants.list || []).map(withMerchant)
        let total = 0
        ;(merchants.regions || []).forEach((r) => {
          total += Number(r.count) || 0
        })
        if (!total) total = list.length
        const benefitText = product && product.benefitDesc ? product.benefitDesc : total ? total + ' 家景区，每天各免首道门票 1 次' : '每天各免首道门票 1 次'
        const banners = BANNERS.map((b) => (b.id === 'main' ? Object.assign({}, b, { subtitle: b.subtitle.replace('{n}', String(total)) }) : b))
        const patch = { loading: false, product, benefitText, merchants: list, merchantTotal: total, banners }
        this.setData(patch)
        wx.setStorageSync(CACHE_KEY, Object.assign({ ts: Date.now() }, patch))
        finish()
      })
      .catch(() => {
        // 保留上次成功数据（已 setData 过），只提示下拉刷新
        this.setData({ loading: false })
        toast('网络异常，请下拉刷新')
        finish()
      })
  },

  onBannerChange(e) {
    this.setData({ bannerIndex: e.detail.current })
  },

  onBannerTap(e) {
    const index = e.currentTarget.dataset.index
    const banner = this.data.banners[index]
    if (!banner) return
    if (banner.target === 'union') this.openUnion()
    else this.goProduct()
  },

  // 卡面下的唯一主按钮
  onPrimary() {
    const primary = this.data.primary
    switch (primary.key) {
      case 'realname':
        return navigateTo('/pages/realname/index?cardId=' + primary.cardId)
      case 'code':
        return navigateTo('/pages/wallet/code?cardId=' + primary.cardId)
      case 'wallet':
        return wx.switchTab({ url: '/pages/wallet/index' })
      case 'buy':
      default:
        return this.goProduct()
    }
  },

  goProduct() {
    wx.switchTab({ url: '/pages/product/detail' })
  },

  goRedeem() {
    navigateTo('/pages/redeem/index')
  },

  goScenic() {
    wx.switchTab({ url: '/pages/scenic/list' })
  },

  goWallet() {
    ensureLogin()
      .then(() => wx.switchTab({ url: '/pages/wallet/index' }))
      .catch(() => {})
  },

  goRecords() {
    ensureLogin()
      .then(() => navigateTo('/pages/records/index'))
      .catch(() => {})
  },

  goMerchant(e) {
    const id = e.currentTarget.dataset.id
    if (!id) return
    navigateTo('/pages/scenic/detail?id=' + id)
  },

  // 工会团购：降级为说明弹层（二维码 + 复制链接），见 components/union-sheet
  openUnion() {
    this.setData({ unionSheet: true })
  },

  closeUnion() {
    this.setData({ unionSheet: false })
  },
})
