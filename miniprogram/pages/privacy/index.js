// U15 个人信息与隐私：文档 4.1 U15、4.5.4。实名信息、授权管理、撤回授权、申请删除（短信验证码）。
const { getPrivacy, revokePrivacy, deleteApply, sendSmsCode } = require('../../api/holder')
const { PRIVACY_POLICY, PRIVACY_AUTH, USER_AGREEMENT, REFUND_RULES } = require('../../common/agreements')
const { toast, errorText, confirm } = require('../../common/ui')
const config = require('../../utils/config')

const SMS_INTERVAL = 60

Page({
  data: {
    loading: true,
    error: false,
    privacy: null,
    popup: '',
    docTitle: '',
    // 开发环境把固定验证码写进占位符，不另加灰字
    smsPlaceholder: config.envVersion === 'develop' ? '验证码（开发环境 123456）' : '请输入验证码',
    docs: { policy: PRIVACY_POLICY, auth: PRIVACY_AUTH, user: USER_AGREEMENT, refund: REFUND_RULES },
    smsSheet: { show: false, code: '', countdown: 0, submitting: false },
  },

  onLoad() {
    this.load()
  },

  onUnload() {
    this.clearTimer()
  },

  load() {
    this.setData({ loading: true, error: false })
    return getPrivacy()
      .then((p) => {
        this.setData({ loading: false, privacy: this.decorate(p || {}) })
      })
      .catch((err) => {
        this.setData({ loading: false, error: true })
        toast(errorText(err))
      })
  },

  decorate(p) {
    const authStatus = Number(p.authStatus)
    const deleteStatus = Number(p.deleteStatus)
    const deleted = deleteStatus === 2
    const realnamed = authStatus === 1 && !!(p.realNameMask || p.idCardMask)
    const time = (v) => (v ? String(v).slice(0, 16) : '')
    return {
      realnamed,
      deleted,
      realName: realnamed ? p.realNameMask : '',
      idCard: realnamed ? p.idCardMask || '' : '',
      mobile: deleted ? '' : p.mobileMask || '',
      authTime: realnamed ? time(p.authTime) : '',
      agreementTime: time(p.agreementTime),
      revokeDisabled: authStatus !== 1 || deleted,
      revokeText: deleted ? '个人信息已删除' : authStatus === 1 ? '撤回授权' : '已撤回',
      deleteDisabled: deleteStatus === 1 || deleted,
      deleteText: deleted ? '个人信息已删除' : deleteStatus === 1 ? '删除申请处理中' : '删除个人信息',
    }
  },

  goRealname() {
    wx.switchTab({ url: '/pages/wallet/index' })
  },

  // 撤回授权：二次确认
  revoke() {
    if (!this.data.privacy || this.data.privacy.revokeDisabled) return
    confirm('撤回授权', '撤回后名下卡片不能核销，卡的状态不变。确定撤回？')
      .then((ok) => {
        if (!ok) return null
        return revokePrivacy()
          .then(() => {
            toast('已撤回授权，名下卡片暂停核销')
            this.load()
          })
          .catch((err) => toast(errorText(err)))
      })
      .catch(() => {})
  },

  // 删除个人信息：二次确认 → 短信验证码弹层
  openDelete() {
    if (!this.data.privacy || this.data.privacy.deleteDisabled) return
    confirm('删除个人信息', '删除后不能恢复，已产生的核销和结算记录会依法保留。继续？')
      .then((ok) => {
        if (!ok) return
        this.setData({ smsSheet: { show: true, code: '', countdown: 0, submitting: false } })
      })
      .catch(() => {})
  },

  closeDelete() {
    if (this.data.smsSheet.submitting) return
    this.clearTimer()
    this.setData({ smsSheet: { show: false, code: '', countdown: 0, submitting: false } })
  },

  onCodeInput(e) {
    const s = this.data.smsSheet
    this.setData({ smsSheet: { show: s.show, code: e.detail.value, countdown: s.countdown, submitting: s.submitting } })
  },

  clearTimer() {
    if (this.timer) {
      clearInterval(this.timer)
      this.timer = null
    }
  },

  // 发送验证码：手机号由后端按持卡人档案发送
  sendSms() {
    if (this.data.smsSheet.countdown > 0) return
    sendSmsCode('', 'privacy_delete')
      .then(() => {
        toast('验证码已发送')
        this.clearTimer()
        const sheet = this.data.smsSheet
        this.setData({ smsSheet: { show: sheet.show, code: sheet.code, countdown: SMS_INTERVAL, submitting: sheet.submitting } })
        this.timer = setInterval(() => {
          const cur = this.data.smsSheet
          const next = cur.countdown - 1
          this.setData({ smsSheet: { show: cur.show, code: cur.code, countdown: next > 0 ? next : 0, submitting: cur.submitting } })
          if (next <= 0) this.clearTimer()
        }, 1000)
      })
      .catch(() => toast('验证码发送失败，稍后再试'))
  },

  submitDelete() {
    const sheet = this.data.smsSheet
    const code = (sheet.code || '').trim()
    if (!/^\d{6}$/.test(code)) {
      toast('请输入 6 位验证码')
      return
    }
    if (sheet.submitting) return
    this.setData({ 'smsSheet.submitting': true })
    deleteApply(code)
      .then(() => {
        this.clearTimer()
        this.setData({ smsSheet: { show: false, code: '', countdown: 0, submitting: false } })
        toast('删除申请已提交，1~3 个工作日内处理')
        this.load()
      })
      .catch((err) => {
        this.setData({ 'smsSheet.submitting': false })
        if (err && err.code === 2003) {
          toast('验证码错误或已过期')
          return
        }
        toast(errorText(err))
      })
  },

  noop() {},

  openDoc(e) {
    const type = e.currentTarget.dataset.type || 'policy'
    const titles = { policy: '隐私政策', auth: '个人信息处理授权', user: '用户协议', refund: '退卡规则' }
    this.setData({ popup: type, docTitle: titles[type] || '' })
  },

  closeDoc() {
    this.setData({ popup: '' })
  },
})
