// U4 实名认证（navigateTo，参数 cardId）：文档 4.1 U4、5.4.1 字段校验、4.5.4 敏感信息单独弹窗。
// 单列表单；两项协议独立：《个人信息处理授权》单独弹窗，《用户协议》《退卡规则》勾选。
// 提交：前端校验（姓名 → 身份证 → 手机号 → 验证码 → 协议）→ POST /cards/{id}/realname → 学生卡进 U4a，否则进卡包。
const { getCard } = require('../../api/card')
const { realname, sendSmsCode } = require('../../api/holder')
const { isValidIdCard, isValidName, isValidMobile, isValidSmsCode } = require('../../common/validate')
const { CARD_STATUS } = require('../../common/enums')
const { PRIVACY_AUTH, USER_AGREEMENT, REFUND_RULES } = require('../../common/agreements')
const { requestSubscribe } = require('../../common/subscribe')
const { toast, errorText, backendMsg, ensureLogin, navigateTo } = require('../../common/ui')
const { monthDayText } = require('../../common/date')
const config = require('../../utils/config')

const SMS_INTERVAL = 60

function deadlineText(card) {
  const fromRedeem = Number(card.sourceType) === 2
  const date = monthDayText(card.realnameDeadline)
  if (fromRedeem) return date ? '请在 ' + date + '前完成实名，逾期兑换码作废，不退款' : '请在 90 天内完成实名，逾期兑换码作废，不退款'
  return date ? '请在 ' + date + '前完成实名，逾期自动全额退款' : '请在 90 天内完成实名，逾期自动全额退款'
}

Page({
  data: {
    cardId: '',
    orderNo: '',
    loading: true,
    card: null,
    realName: '',
    idCardNo: '',
    mobile: '',
    smsCode: '',
    phoneCode: '',
    hasPhoneCode: false,
    smsSent: false,
    countdown: 0,
    // 开发环境把固定验证码写进占位符，不另加灰字
    smsPlaceholder: config.envVersion === 'develop' ? '验证码（开发环境 123456）' : '请输入验证码',
    authAgreed: false,
    agreementAgreed: false,
    errorField: '',
    errorMsg: '',
    submitting: false,
    popup: '',
    privacyAuth: PRIVACY_AUTH,
    agreements: { user: USER_AGREEMENT, refund: REFUND_RULES },
  },

  onLoad(query) {
    const q = query || {}
    this.setData({ cardId: q.cardId || '', orderNo: q.orderNo || '' })
    ensureLogin()
      .then(() => getCard(this.data.cardId))
      .then((card) => this.setCard(card || {}))
      .catch((err) => this.onCardError(err))
  },

  onUnload() {
    this.clearTimer()
  },

  setCard(card) {
    const status = Number(card.status)
    if (!isNaN(status) && status !== CARD_STATUS.PENDING_REALNAME) {
      const title = status === CARD_STATUS.REFUNDED ? '这张卡已退款' : status === CARD_STATUS.VOID ? '这张卡已失效' : '这张卡不需要实名'
      wx.showModal({
        title,
        content: '请到「我的订单」查看',
        showCancel: false,
        complete() {
          wx.redirectTo({ url: '/pages/order/list' })
        },
      })
      this.setData({ loading: false })
      return
    }
    this.setData({
      loading: false,
      card: {
        cardNo: card.cardNo || '',
        tip: deadlineText(card),
      },
    })
  },

  onCardError(err) {
    this.setData({ loading: false })
    const code = err && err.code
    if (code === 3013 || code === 3012 || code === 4004) {
      const title = code === 3013 ? '这张卡已退款' : code === 3012 ? '这张卡已失效' : '实名已超期'
      wx.showModal({
        title,
        content: backendMsg(err) || '请到「我的订单」查看',
        showCancel: false,
        complete() {
          wx.redirectTo({ url: '/pages/order/list' })
        },
      })
      return
    }
    if (code === 2002 || code === 3001) {
      toast(errorText(err))
      setTimeout(() => wx.navigateBack(), 800)
      return
    }
    toast(errorText(err))
  },

  // ---------- 输入 ----------
  onNameInput(e) {
    this.setData({ realName: e.detail.value, errorField: '', errorMsg: '' })
  },

  onIdInput(e) {
    this.setData({ idCardNo: e.detail.value, errorField: '', errorMsg: '' })
  },

  onMobileInput(e) {
    this.setData({ mobile: e.detail.value, errorField: '', errorMsg: '' })
  },

  onSmsInput(e) {
    this.setData({ smsCode: e.detail.value, errorField: '', errorMsg: '' })
  },

  clearTimer() {
    if (this.timer) {
      clearInterval(this.timer)
      this.timer = null
    }
  },

  startCountdown() {
    this.clearTimer()
    this.setData({ smsSent: true, countdown: SMS_INTERVAL })
    this.timer = setInterval(() => {
      const next = this.data.countdown - 1
      this.setData({ countdown: next > 0 ? next : 0 })
      if (next <= 0) this.clearTimer()
    }, 1000)
  },

  // 「获取验证码」：先校验手机号格式，再发短信；60 秒倒计时
  sendSms() {
    if (this.data.countdown > 0) return
    const mobile = this.data.mobile.trim()
    if (!isValidMobile(mobile)) {
      this.fail('mobile', '手机号格式有误，请输入 11 位手机号')
      return
    }
    sendSmsCode(mobile, 'realname')
      .then(() => {
        toast('验证码已发送')
        this.startCountdown()
      })
      .catch((err) => toast(backendMsg(err) || '验证码发送失败，稍后再试'))
  },

  // 微信手机号快速验证：组件只返回 code，不返回号码本身
  onGetPhoneNumber(e) {
    const detail = e.detail || {}
    if (detail.code) {
      this.setData({ phoneCode: detail.code, hasPhoneCode: true })
      return
    }
    toast('请手动输入手机号')
  },

  // ---------- 协议 ----------
  openAuthPopup() {
    this.setData({ popup: 'auth' })
  },

  openAgreement(e) {
    this.setData({ popup: e.currentTarget.dataset.type || '' })
  },

  closePopup() {
    this.setData({ popup: '' })
  },

  noop() {},

  agreeAuth() {
    this.setData({ authAgreed: true, popup: '', errorField: '', errorMsg: '' })
  },

  onAgreementChange(e) {
    const values = e.detail.value || []
    this.setData({ agreementAgreed: values.indexOf('ok') >= 0, errorField: '', errorMsg: '' })
  },

  goStudent() {
    const q = 'cardId=' + this.data.cardId + (this.data.orderNo ? '&orderNo=' + this.data.orderNo : '')
    navigateTo('/pages/realname/student?' + q)
  },

  // ---------- 提交 ----------
  validate() {
    const d = this.data
    if (!isValidName(d.realName)) return this.fail('realName', '姓名格式有误，请与身份证一致')
    if (!isValidIdCard(d.idCardNo)) return this.fail('idCardNo', '身份证号有误，请核对')
    if (!isValidMobile(d.mobile)) return this.fail('mobile', '手机号格式有误，请输入 11 位手机号')
    if (!d.hasPhoneCode && !isValidSmsCode(d.smsCode)) return this.fail('smsCode', '请输入 6 位验证码')
    if (!d.authAgreed || !d.agreementAgreed) return this.fail('', '请先同意授权与协议')
    return true
  },

  fail(field, msg) {
    this.setData({ errorField: field, errorMsg: msg })
    toast(msg)
    return false
  },

  submit() {
    if (this.data.submitting || this.data.loading) return
    if (!this.validate()) return
    const d = this.data
    const payload = {
      realName: d.realName.trim(),
      idCardNo: d.idCardNo.trim().toUpperCase(),
      mobile: d.mobile.trim(),
      authAgreed: true,
      agreementAgreed: true,
    }
    if (!d.hasPhoneCode) payload.smsCode = d.smsCode
    else payload.phoneCode = d.phoneCode
    this.setData({ submitting: true })
    ensureLogin()
      .then(() => {
        requestSubscribe('realname').catch(() => false)
        return realname(d.cardId, payload)
      })
      .then((res) => {
        this.setData({ submitting: false })
        const status = res ? Number(res.status) : NaN
        if ((res && res.needStudentVerify === true) || status === CARD_STATUS.REVIEWING) {
          toast('实名成功，请上传学生证')
          const q = 'cardId=' + d.cardId + (d.orderNo ? '&orderNo=' + d.orderNo : '')
          setTimeout(() => wx.redirectTo({ url: '/pages/realname/student?' + q }), 600)
          return
        }
        if (status === CARD_STATUS.ACTIVE) {
          toast('实名成功，有效期至 ' + (res.expireDate || ''))
        } else {
          toast('实名成功')
        }
        const app = getApp()
        if (app && app.globalData) app.globalData.currentCardId = d.cardId
        setTimeout(() => wx.switchTab({ url: '/pages/wallet/index' }), 600)
      })
      .catch((err) => {
        this.setData({ submitting: false })
        this.onSubmitError(err)
      })
  },

  onSubmitError(err) {
    const code = err && err.code
    const msg = backendMsg(err)
    if (code === 4001) {
      this.fail('', '每张身份证最多 2 张卡，特殊情况请联系客服')
      return
    }
    if (code === 4002) {
      if (/身份证/.test(msg)) this.fail('idCardNo', '身份证号有误，请核对')
      else if (/姓名/.test(msg)) this.fail('realName', '姓名格式有误，请与身份证一致')
      else this.fail('', msg)
      return
    }
    if (code === 2003) {
      this.fail('smsCode', '验证码错误或已过期')
      return
    }
    if (code === 1001) {
      if (/手机/.test(msg)) this.fail('mobile', '手机号格式有误，请输入 11 位手机号')
      else if (/协议|授权/.test(msg)) this.fail('', '请先同意授权与协议')
      else this.fail('', msg)
      return
    }
    if (code === 3013 || code === 3012 || code === 4004) {
      this.onCardError(err)
      return
    }
    this.fail('', errorText(err))
  },
})
