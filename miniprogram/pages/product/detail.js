// U2 购卡（tab 页，不能带参数）：文档 4.1 U2。卡种做成可选行，底部一个主按钮「立即购卡」（DESIGN.md 5 U2）。
// 用 getProducts() 取第一个上架产品 id，再 getProduct(id) 取 prices / merchants / usageRules / refundRuleText。
const { getProducts, getProduct } = require('../../api/product')
const { getPrivacy } = require('../../api/holder')
const { priceOfChannel, priceRuleIdOf, unionLowestPrice } = require('../../common/price')
const { DEFAULT_USAGE_RULES } = require('../../common/agreements')
const { toast, errorText, isNetworkError, ensureLogin, confirm, navigateTo } = require('../../common/ui')
const { formatMoney } = require('../../utils/format')

function priceRow(rule) {
  if (!rule) return null
  const text = formatMoney(rule.price)
  return {
    price: text,
    priceNum: text.replace(/^¥/, '').replace(/\.00$/, ''),
    note: rule.note || '',
    soldOut: rule.soldOut === true,
    ruleId: priceRuleIdOf(rule),
  }
}

function splitLines(text, fallback) {
  const s = typeof text === 'string' ? text.trim() : ''
  if (!s) return fallback
  return s
    .split(/\r?\n|[；;]/)
    .map((line) => line.replace(/^[\d一二三四五六七八九十]+[.、．)\s]*/, '').trim())
    .filter((line) => !!line)
    .slice(0, 4)
}

Page({
  data: {
    loading: true,
    error: false,
    empty: false,
    product: null,
    selectedChannel: 2,
    selectedPrice: '',
    selectedSoldOut: false,
    unionSheet: false,
  },

  onLoad() {
    this.load()
  },

  load() {
    this.setData({ loading: true, error: false })
    return getProducts()
      .then((list) => {
        const first = list && list.length ? list[0] : null
        if (!first || first.id === undefined || first.id === null) {
          this.setData({ loading: false, empty: true, product: null })
          return null
        }
        return getProduct(first.id).then((p) => {
          this.setData({ loading: false, empty: false, product: this.decorate(p || first) })
          this.refreshSelected()
          return p
        })
      })
      .catch((err) => {
        this.setData({ loading: false })
        if (err && err.code === 1001) {
          toast('该卡种已下架')
          wx.switchTab({ url: '/pages/home/index' })
          return
        }
        if (!isNetworkError(err)) toast(errorText(err))
        this.setData({ error: true })
      })
  },

  decorate(p) {
    const prices = Array.isArray(p.prices) ? p.prices : []
    const union = unionLowestPrice(prices)
    const unionRow = priceRow(union)
    const merchants = (Array.isArray(p.merchants) ? p.merchants : []).map((m) => ({
      id: m.id,
      name: m.name || '',
      tier: m.tier ? m.tier + ' 档' : '',
      benefitDesc: m.benefitDesc || '',
    }))
    return {
      id: p.id,
      productName: p.productName || '阳泉文旅权益年卡',
      cover: p.cover || p.imageUrl || '',
      validDays: p.validDays || 365,
      citizen: priceRow(priceOfChannel(prices, 2)),
      union: unionRow,
      student: priceRow(priceOfChannel(prices, 3)),
      merchants,
      usageRules: splitLines(p.usageRules, DEFAULT_USAGE_RULES),
      refundRuleText: (typeof p.refundRuleText === 'string' && p.refundRuleText.trim()) || '开卡后不支持退款',
    }
  },

  // 底部主按钮的文字随选中的卡种变化
  refreshSelected() {
    const product = this.data.product
    if (!product) return
    const row = this.data.selectedChannel === 3 ? product.student : product.citizen
    this.setData({ selectedPrice: row ? row.price : '', selectedSoldOut: !!(row && row.soldOut) })
  },

  onSelectChannel(e) {
    const channel = Number(e.currentTarget.dataset.channel) === 3 ? 3 : 2
    const product = this.data.product
    const row = channel === 3 ? product.student : product.citizen
    if (row && row.soldOut) {
      toast('该卡种已售罄，请选其他卡种')
      return
    }
    this.setData({ selectedChannel: channel })
    this.refreshSelected()
  },

  onRetry() {
    this.load()
  },

  goHome() {
    wx.switchTab({ url: '/pages/home/index' })
  },

  // 底部「立即购卡」：按选中的卡种走
  onBuy() {
    if (this.data.selectedChannel === 3) this.buyStudent()
    else this.buyCitizen()
  },

  // 市民卡：直接进 U3
  buyCitizen() {
    this.buy(2)
  },

  // 学生卡：先弹确认 → 进 U3（渠道 = 学生）
  buyStudent() {
    const row = this.data.product && this.data.product.student
    if (!row) return
    if (row.soldOut) {
      toast('该卡种已售罄，请选其他卡种')
      return
    }
    ensureLogin()
      .then(() =>
        getPrivacy()
          .then((privacy) => {
            // 文档要求判断「该用户已实名的证件是否已有学生卡」；GET /holder/privacy 没有明确字段，按兼容字段判断
            const hasStudent = privacy && (privacy.hasStudentCard === true || Number(privacy.studentCardCount) > 0)
            if (hasStudent) {
              toast('同一证件限 1 张学生卡')
              return false
            }
            return true
          })
          .catch(() => true),
      )
      .then((allowed) => {
        if (!allowed) return
        return confirm('学生卡', '学生卡需要上传学生证，审核通过后才能使用').then((ok) => {
          if (ok) this.goConfirm(3)
        })
      })
      .catch(() => {})
  },

  buy(channelType) {
    const product = this.data.product
    if (!product) return
    const row = channelType === 3 ? product.student : product.citizen
    if (!row || row.ruleId === '') {
      toast('价格信息暂不可用')
      return
    }
    if (row.soldOut) {
      toast('该卡种已售罄，请选其他卡种')
      return
    }
    ensureLogin()
      .then(() => this.goConfirm(channelType))
      .catch(() => {})
  },

  goConfirm(channelType) {
    const product = this.data.product
    const row = channelType === 3 ? product.student : product.citizen
    navigateTo('/pages/order/confirm?productId=' + product.id + '&priceRuleId=' + row.ruleId + '&channelType=' + channelType)
  },

  goRedeem() {
    navigateTo('/pages/redeem/index')
  },

  goMerchant(e) {
    const id = e.currentTarget.dataset.id
    if (id === undefined || id === null) return
    navigateTo('/pages/scenic/detail?id=' + id)
  },

  goFaq() {
    navigateTo('/pages/faq/index')
  },

  openUnion() {
    this.setData({ unionSheet: true })
  },

  closeUnion() {
    this.setData({ unionSheet: false })
  },
})
