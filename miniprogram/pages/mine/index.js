// U13 我的（tab 页）：文档 4.1 U13。顶部：头像昵称、脱敏手机号、实名状态、有效卡数；下面是菜单行；客服电话一行。
// 两个接口都失败时静默降级（显示「—」），不弹错误；onShow 刷新（从 U4 / U15 返回时状态要更新）。
const { getPrivacy } = require('../../api/holder')
const { listCards } = require('../../api/card')
const { CARD_STATUS, SERVICE_PHONE } = require('../../common/enums')
const { toast, ensureLogin, navigateTo } = require('../../common/ui')

const AVATAR_KEY = 'yq.avatar'
const NICKNAME_KEY = 'yq.nickname'

// 菜单：needLogin 为 true 的项点击时先 ensureLogin
const MENU = [
  { key: 'orders', title: '我的订单', sub: '购卡、续费、退款', icon: '单', needLogin: true },
  { key: 'redeem', title: '兑换码激活', sub: '工会发放的兑换码', icon: '码', needLogin: true },
  { key: 'records', title: '核销记录', sub: '每次入园的记录', icon: '记', needLogin: true },
  { key: 'renew', title: '续费', sub: '到期前 30 天可续', icon: '续', needLogin: true },
  { key: 'union', title: '工会团购', sub: '对公转账，支持专票', icon: '工', needLogin: false },
  { key: 'faq', title: '常见问题', sub: '卡能退吗、节假日能不能用', icon: '问', needLogin: false },
  { key: 'privacy', title: '个人信息与隐私', sub: '授权、撤回与删除', icon: '隐', needLogin: true },
]

Page({
  data: {
    avatar: '',
    avatarChar: '客',
    nickname: '',
    mobileText: '',
    authText: '',
    authTag: '',
    cardCountText: '',
    menu: MENU,
    servicePhone: SERVICE_PHONE,
  },

  onShow() {
    this.applyNickname(wx.getStorageSync(NICKNAME_KEY) || '')
    this.setData({ avatar: wx.getStorageSync(AVATAR_KEY) || '' })
    this.loadUser()
  },

  applyNickname(nickname) {
    const name = typeof nickname === 'string' ? nickname : ''
    this.setData({ nickname: name, avatarChar: name ? name.charAt(0) : '客' })
  },

  loadUser() {
    ensureLogin()
      .then(() => Promise.all([getPrivacy(), listCards()]))
      .then((result) => {
        const privacy = result[0] || {}
        const cards = Array.isArray(result[1]) ? result[1] : []
        let active = 0
        cards.forEach((c) => {
          if (Number(c.status) === CARD_STATUS.ACTIVE) active++
        })
        const authStatus = Number(privacy.authStatus)
        this.setData({
          mobileText: privacy.mobileMask || '',
          authText: authStatus === 1 ? '已实名' : authStatus === 0 ? '未实名' : '',
          authTag: authStatus === 1 ? 'tag-green' : authStatus === 0 ? 'tag-orange' : '',
          cardCountText: active ? '有效卡 ' + active + ' 张' : cards.length ? '名下 ' + cards.length + ' 张卡' : '',
        })
      })
      .catch(() => {
        // 静默降级
        this.setData({ mobileText: '', authText: '', authTag: '', cardCountText: '' })
      })
  },

  onChooseAvatar(e) {
    const url = e.detail && e.detail.avatarUrl
    if (!url) return
    wx.setStorageSync(AVATAR_KEY, url)
    this.setData({ avatar: url })
  },

  onNicknameBlur(e) {
    const value = (e.detail.value || '').trim()
    wx.setStorageSync(NICKNAME_KEY, value)
    this.applyNickname(value)
  },

  goWallet() {
    wx.switchTab({ url: '/pages/wallet/index' })
  },

  onCall() {
    wx.makePhoneCall({ phoneNumber: SERVICE_PHONE, fail: () => toast('暂无法拨打电话') })
  },

  onMenu(e) {
    const key = e.currentTarget.dataset.key
    const item = MENU.find((m) => m.key === key)
    if (!item) return
    const go = () => {
      switch (key) {
        case 'orders':
          return navigateTo('/pages/order/list')
        case 'redeem':
          return navigateTo('/pages/redeem/index')
        case 'records':
          return navigateTo('/pages/records/index')
        case 'renew':
          return navigateTo('/pages/renew/index')
        case 'union':
          // 购卡页有工会团购入口，避免重复实现
          return wx.switchTab({ url: '/pages/product/detail' })
        case 'faq':
          return navigateTo('/pages/faq/index')
        case 'privacy':
          return navigateTo('/pages/privacy/index')
        default:
          return undefined
      }
    }
    if (item.needLogin) {
      ensureLogin()
        .then(go)
        .catch(() => {})
      return
    }
    go()
  },
})
