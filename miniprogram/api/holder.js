// 实名与隐私接口（文档 7.2.1 #10、#11、#20~#22）。写接口自动带 requestId。
const { get, post } = require('../utils/request')
const { newRequestId } = require('../common/uuid')

/** GET /holder/privacy → {realNameMask, idCardMask, mobileMask, authStatus, authTime, deleteStatus, agreementTime} */
function getPrivacy() {
  return get('/holder/privacy')
}

/** POST /holder/privacy/revoke → authStatus=0；名下卡暂停核销 */
function revokePrivacy() {
  return post('/holder/privacy/revoke', { requestId: newRequestId() })
}

/** POST /holder/privacy/delete-apply {smsCode} → deleteStatus=1；2003（验证码错误） */
function deleteApply(smsCode) {
  return post('/holder/privacy/delete-apply', { smsCode, requestId: newRequestId() })
}

/**
 * POST /cards/{id}/realname → {status, startDate, expireDate, needStudentVerify}
 * payload: {realName, idCardNo, mobile, smsCode（用微信手机号组件时可不传）, phoneCode, authAgreed, agreementAgreed}
 * 错误码：4001（一证超限）、4002（格式错误）、3013 / 3012（卡已失效）、1001、2003。
 */
function realname(cardId, payload) {
  const p = payload || {}
  const body = {
    realName: p.realName,
    idCardNo: p.idCardNo,
    mobile: p.mobile,
    authAgreed: p.authAgreed !== false,
    agreementAgreed: p.agreementAgreed !== false,
    requestId: newRequestId(),
  }
  if (p.smsCode) body.smsCode = p.smsCode
  if (p.phoneCode) body.phoneCode = p.phoneCode
  return post('/cards/' + cardId + '/realname', body)
}

/** POST /cards/{id}/student-verify {imageUrls（1~2 个）} → verifyStatus=0、cardStatus=5；1001 */
function studentVerify(cardId, imageUrls) {
  const urls = Array.isArray(imageUrls) ? imageUrls.filter((u) => !!u) : []
  return post('/cards/' + cardId + '/student-verify', { imageUrls: urls, requestId: newRequestId() })
}

/**
 * POST /sms/send {mobile, scene} —— 文档 7.2.1 没有用户端发验证码的接口，这是占位契约：
 * scene ∈ 'realname' | 'privacy_delete'；后端未提供时 reject，页面提示「验证码发送失败」。
 */
function sendSmsCode(mobile, scene) {
  const body = { scene, requestId: newRequestId() }
  if (mobile) body.mobile = mobile
  return post('/sms/send', body)
}

module.exports = { getPrivacy, revokePrivacy, deleteApply, realname, studentVerify, sendSmsCode }
