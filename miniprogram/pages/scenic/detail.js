// U8 景区详情（参数 id）：文档 4.1 U8。头图与标题、本卡权益写成一句话（按接口实际值拼）、到访信息、电话 / 去这里 / 出示动态码。
// 不展示结算单价等商务条款；未持卡用户底部是「去购卡」。
const { getMerchant } = require('../../api/merchant')
const { listCards } = require('../../api/card')
const { BENEFIT_TYPE_NAMES } = require('../../common/enums')
const { parseExcludeDates, limitText } = require('../../common/benefit')
const { toast, errorText, isNetworkError, navigateTo } = require('../../common/ui')
const auth = require('../../utils/auth')

function images(m) {
  const list = []
  if (Array.isArray(m.images)) m.images.forEach((u) => u && list.push(u))
  if (m.cover && list.indexOf(m.cover) < 0) list.unshift(m.cover)
  return list
}

function dateParts(value) {
  const m = /^(\d{4})-(\d{1,2})-(\d{1,2})/.exec(String(value || ''))
  return m ? { y: Number(m[1]), mo: Number(m[2]), d: Number(m[3]) } : null
}

// 不可用日期写成一句话：「10 月 1 日至 7 日不可用」
function excludeSentence(excludeDates) {
  const parts = parseExcludeDates(excludeDates)
    .map((r) => {
      const s = dateParts(r.start)
      const e = dateParts(r.end)
      if (!s) return ''
      if (!e || (e.y === s.y && e.mo === s.mo && e.d === s.d)) return s.mo + ' 月 ' + s.d + ' 日'
      if (e.y === s.y && e.mo === s.mo) return s.mo + ' 月 ' + s.d + ' 日至 ' + e.d + ' 日'
      return s.mo + ' 月 ' + s.d + ' 日至 ' + e.mo + ' 月 ' + e.d + ' 日'
    })
    .filter((t) => !!t)
  return parts.length ? parts.join('、') + '不可用' : ''
}

// 权益一句话：「每天免首道门票 1 次」
function benefitSentence(b, m) {
  const type = Number((b && b.benefitType) || m.benefitType)
  const desc = (b && b.benefitDesc) || m.benefitDesc || ''
  if (type === 1) {
    const perDay = limitText(b && b.limitPerDay)
    return perDay === '不限' ? '免首道门票，不限次数' : '每天免首道门票 ' + perDay
  }
  return desc || '持卡享' + (BENEFIT_TYPE_NAMES[type] || '景区权益')
}

Page({
  data: {
    loading: true,
    error: false,
    m: null,
    hasCard: false,
    imageIndex: 0,
  },

  onLoad(query) {
    this.id = (query && query.id) || ''
    this.load()
  },

  load() {
    this.setData({ loading: true, error: false })
    getMerchant(this.id)
      .then((m) => {
        this.setData({ loading: false, m: this.decorate(m || {}) })
        this.checkCard()
      })
      .catch((err) => {
        this.setData({ loading: false })
        if (err && err.code === 1001) {
          toast('这个景区暂未开放权益')
          wx.switchTab({ url: '/pages/scenic/list' })
          return
        }
        if (!isNetworkError(err)) toast(errorText(err))
        this.setData({ error: true })
      })
  },

  onRetry() {
    this.load()
  },

  decorate(m) {
    const b = m.benefit || {}
    const tier = m.tier === undefined || m.tier === null ? '' : String(m.tier).toUpperCase()
    const yearLimit = b.limitPerYear ? limitText(b.limitPerYear) : ''
    return {
      name: m.name || '',
      initial: (m.name || '').charAt(0),
      regionName: m.regionName || '',
      tierText: tier ? tier + ' 档' : '',
      intro: m.intro || m.description || m.desc || '',
      images: images(m),
      benefitLine: benefitSentence(b, m),
      yearLine: yearLimit ? '每年 ' + yearLimit : '',
      excludeLine: excludeSentence(b.excludeDates),
      openTime: m.openTime || '',
      address: m.address || '',
      parking: m.parking || m.parkingDesc || '',
      phone: m.phone || '',
      lng: m.lng,
      lat: m.lat,
    }
  },

  // 是否持卡：未登录或 listCards 为空 / 失败 → 未持卡
  checkCard() {
    if (!auth.getToken()) {
      this.setData({ hasCard: false })
      return
    }
    listCards()
      .then((cards) => this.setData({ hasCard: !!(cards && cards.length) }))
      .catch(() => this.setData({ hasCard: false }))
  },

  onImageChange(e) {
    this.setData({ imageIndex: e.detail.current })
  },

  call() {
    const phone = this.data.m && this.data.m.phone
    if (!phone) {
      toast('这个景区没有留下电话')
      return
    }
    wx.makePhoneCall({ phoneNumber: String(phone), fail: () => {} })
  },

  openMap() {
    const m = this.data.m
    if (!m || m.lng === undefined || m.lng === null || m.lat === undefined || m.lat === null || m.lng === '' || m.lat === '') {
      toast('这个景区暂无位置信息')
      return
    }
    wx.openLocation({
      latitude: Number(m.lat),
      longitude: Number(m.lng),
      name: m.name,
      address: m.address,
      fail: () => toast('暂时打不开地图'),
    })
  },

  showCode() {
    const app = getApp()
    const cardId = app && app.globalData ? app.globalData.currentCardId : ''
    navigateTo('/pages/wallet/code' + (cardId ? '?cardId=' + cardId : ''))
  },

  goBuy() {
    wx.switchTab({ url: '/pages/product/detail' })
  },
})
