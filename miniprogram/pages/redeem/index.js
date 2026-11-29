// U10 兑换码激活：文档 4.1 U10、5.2。3 组 × 4 位输入、自动大写、粘贴整串自动分组；
// 前端只校验长度 12 与字符集；错误码 6001 / 6002 / 6003 / 6004 指定文案；兑换成功 → 待实名卡 → U4。
const { redeem } = require('../../api/redeem')
const { listCards } = require('../../api/card')
const { normalizeRedeemCode, groupRedeemCode, validateRedeemCode, splitRedeemCode } = require('../../common/redeem-code')
const { monthDayText } = require('../../common/date')
const { requestSubscribe } = require('../../common/subscribe')
const { toast, errorText, backendMsg, ensureLogin, confirm } = require('../../common/ui')

const ERROR_TEXT = {
  6001: '码有误，请核对',
  6002: '该码已被使用',
  6003: '该码已过期',
  6004: '该码已失效，请联系工会经办人',
}

function dateOnly(v) {
  return v ? String(v).slice(0, 10) : ''
}

Page({
  data: {
    parts: ['', '', ''],
    focusIdx: 0,
    preview: '',
    hint: '',
    valid: false,
    submitting: false,
    step: 0,
    result: null,
  },

  onPartInput(e) {
    const idx = Number(e.currentTarget.dataset.idx)
    const normalized = normalizeRedeemCode(e.detail.value)
    // 任一组输入长度 > 4：按粘贴整串处理，规范化后重新分组填充
    if (normalized.length > 4) {
      this.fill(normalized)
      return
    }
    const parts = this.data.parts.slice()
    parts[idx] = normalized.slice(0, 4)
    let focusIdx = this.data.focusIdx
    if (parts[idx].length >= 4 && idx < 2) focusIdx = idx + 1
    this.setData({ parts, focusIdx })
    this.refresh(parts)
  },

  onPaste(e) {
    const text = e.detail && e.detail.clipboardData
    const code = normalizeRedeemCode(text)
    if (code) this.fill(code)
  },

  // 退格到空时回到上一组
  onKeydown(e) {
    const idx = Number(e.currentTarget.dataset.idx)
    const key = e.detail && e.detail.key
    if (key !== 'Backspace' || idx <= 0) return
    if (!this.data.parts[idx]) this.setData({ focusIdx: idx - 1 })
  },

  fill(code) {
    const parts = splitRedeemCode(code)
    const focusIdx = code.length >= 8 ? 2 : code.length >= 4 ? 1 : 0
    this.setData({ parts, focusIdx })
    this.refresh(parts)
  },

  refresh(parts) {
    const code = parts.join('')
    const v = validateRedeemCode(code)
    let hint = ''
    if (code.length > 0) {
      // 字符集错误即时提示；长度不足只显示进度（提交时再提示「兑换码为 12 位」）
      if (v.msg && v.msg.indexOf('不含') >= 0) hint = v.msg
      else if (!v.valid) hint = '已输入 ' + code.length + ' / 12 位'
    }
    this.setData({ preview: code ? groupRedeemCode(code) : '', hint, valid: v.valid })
  },

  // 「立即兑换」
  submit() {
    if (this.data.submitting) return
    const code = this.data.parts.join('')
    const v = validateRedeemCode(code)
    if (!v.valid) {
      toast(v.msg)
      return
    }
    this.setData({ submitting: true })
    ensureLogin()
      .then(() => {
        requestSubscribe('redeem').catch(() => false)
        return redeem(code)
      })
      .then((res) => this.onSuccess(res, code))
      .catch((err) => this.onError(err, code))
  },

  onSuccess(res, code) {
    const card = (res && res.card) || {}
    const expireDate = dateOnly(card.expireDate)
    const deadline = dateOnly(card.realnameDeadline)
    const redeemExpireTime = dateOnly((res && (res.redeemExpireTime || res.expireTime)) || card.redeemExpireTime)
    this.setData({
      submitting: false,
      step: 1,
      result: {
        code,
        cardId: card.cardId,
        productName: (res && res.productName) || card.productName || '阳泉文旅权益年卡',
        expireText: expireDate ? '有效期至 ' + expireDate : '自领取日起 365 天',
        realnameDeadline: deadline ? '请在 ' + monthDayText(deadline) + '前完成实名，逾期兑换码作废，不退款' : '请在 90 天内完成实名，逾期兑换码作废，不退款',
        redeemExpireTime,
      },
    })
    toast('兑换成功')
  },

  onError(err, code) {
    this.setData({ submitting: false })
    const c = err && err.code
    const text = backendMsg(err) || ERROR_TEXT[c] || errorText(err)
    if (c === 6002) {
      // 文档：若该码已被当前用户兑换，提示并直接跳到对应卡（列表项带 redeemCode / code 字段时才能判断）
      listCards()
        .then((cards) => {
          const mine = (cards || []).find((x) => x && (x.redeemCode === code || x.code === code))
          if (!mine) {
            toast(text)
            return null
          }
          return confirm('该码已由您兑换', '是否查看该卡？').then((ok) => {
            if (!ok) return null
            const app = getApp()
            if (app && app.globalData) app.globalData.currentCardId = mine.cardId
            wx.switchTab({ url: '/pages/wallet/index' })
            return null
          })
        })
        .catch(() => toast(text))
      return
    }
    toast(text)
  },

  goRealname() {
    const r = this.data.result
    if (!r || !r.cardId) return
    wx.redirectTo({ url: '/pages/realname/index?cardId=' + r.cardId })
  },

  later() {
    const r = this.data.result
    const app = getApp()
    if (r && r.cardId && app && app.globalData) app.globalData.currentCardId = r.cardId
    wx.switchTab({ url: '/pages/wallet/index' })
  },
})
