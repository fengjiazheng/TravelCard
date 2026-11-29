// U7 景区列表（tab 页）：文档 4.1 U7。搜索（300ms 防抖）、区域筛选 chip、按区域分组的景区列表。不需要登录。
const { getMerchants } = require('../../api/merchant')
const { benefitTagClass, benefitTagText } = require('../../common/benefit')
const { toast, errorText, navigateTo } = require('../../common/ui')

const SEARCH_DELAY = 300

// 头像按档位着色
const TIER_THEME = { A: 'tier-a', B: 'tier-b', C: 'tier-c', D: 'tier-d' }

function decorate(m, i) {
  const tier = m.tier === undefined || m.tier === null ? '' : String(m.tier).toUpperCase()
  return {
    idx: i,
    id: m.id,
    name: m.name || '',
    initial: (m.name || '').charAt(0),
    tier,
    tierText: tier ? tier + ' 档' : '',
    theme: TIER_THEME[tier] || 'tier-x',
    regionName: m.regionName || '其他',
    tagClass: benefitTagClass(m.benefitType),
    tagText: benefitTagText(m.benefitType),
    benefitDesc: m.benefitDesc || '',
  }
}

function group(list) {
  const groups = []
  const index = {}
  list.forEach((item) => {
    const key = item.regionName
    if (index[key] === undefined) {
      index[key] = groups.length
      groups.push({ name: key, items: [] })
    }
    groups[index[key]].items.push(item)
  })
  return groups
}

Page({
  data: {
    loading: true,
    error: false,
    keyword: '',
    region: '',
    regions: [],
    total: 0,
    groups: [],
    emptyText: '还没有景区',
  },

  onLoad() {
    this.allRegions = []
    this.load()
  },

  onPullDownRefresh() {
    this.load(() => wx.stopPullDownRefresh())
  },

  load(done) {
    const finish = () => {
      if (typeof done === 'function') done()
    }
    const params = {}
    if (this.data.keyword) params.keyword = this.data.keyword
    if (this.data.region) params.region = this.data.region
    this.setData({ loading: !this.data.groups.length })
    getMerchants(params)
      .then((res) => {
        const list = (res.list || []).map(decorate)
        const noFilter = !this.data.keyword && !this.data.region
        if (noFilter || !this.allRegions.length) {
          this.allRegions = res.regions || []
          let total = 0
          this.allRegions.forEach((r) => {
            total += Number(r.count) || 0
          })
          this.setData({ regions: this.allRegions, total: total || list.length })
        }
        this.setData({
          loading: false,
          error: false,
          groups: group(list),
          emptyText: this.data.keyword ? '没有找到相关景区' : '还没有景区',
        })
        finish()
      })
      .catch((err) => {
        this.setData({ loading: false, error: true })
        toast(errorText(err))
        finish()
      })
  },

  onRetry() {
    this.setData({ error: false })
    this.load()
  },

  onSearchInput(e) {
    const keyword = (e.detail.value || '').trim()
    this.setData({ keyword })
    if (this.searchTimer) clearTimeout(this.searchTimer)
    this.searchTimer = setTimeout(() => {
      this.searchTimer = null
      this.load()
    }, SEARCH_DELAY)
  },

  onSearchClear() {
    if (this.searchTimer) clearTimeout(this.searchTimer)
    this.setData({ keyword: '' })
    this.load()
  },

  onRegion(e) {
    const name = e.currentTarget.dataset.name || ''
    this.setData({ region: this.data.region === name ? '' : name })
    this.load()
  },

  onUnload() {
    if (this.searchTimer) clearTimeout(this.searchTimer)
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id
    if (id === undefined || id === null) return
    navigateTo('/pages/scenic/detail?id=' + id)
  },
})
