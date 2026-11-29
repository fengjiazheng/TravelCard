// 请求封装：对接后端统一返回结构 {code, msg, data, traceId}（文档 7.1）。
// - 自动带 Authorization: Bearer <token>
// - code=0 resolve(data)；非 0 reject(ApiError)；2001 清登录态并自动重新登录后重试一次
// - 默认超时 8 秒
const config = require('./config')
const auth = require('./auth')

class ApiError extends Error {
  constructor(code, msg, traceId) {
    super(msg || '请求失败')
    this.name = 'ApiError'
    this.code = code
    this.traceId = traceId
    // 后端原始 msg（可能为空）；页面需要「msg 为空时用指定文案」时用它判断
    this.rawMsg = typeof msg === 'string' ? msg : ''
  }
}

function rawRequest(options) {
  return new Promise((resolve, reject) => {
    const token = auth.getToken()
    wx.request({
      url: config.apiBase + options.url,
      method: options.method || 'GET',
      data: options.data,
      timeout: options.timeout || 8000,
      header: Object.assign(
        { 'content-type': 'application/json' },
        token ? { Authorization: 'Bearer ' + token } : {},
        options.header || {},
      ),
      success: resolve,
      fail(err) {
        if (err && /timeout/i.test(String(err.errMsg || ''))) {
          reject(new ApiError(-2, '网络异常，请稍后重试'))
        } else {
          reject(new ApiError(-1, '网络异常，请检查网络'))
        }
      },
    })
  })
}

function request(options, retried) {
  return rawRequest(options).then((res) => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return body.data
      if (body.code === 2001 && !retried) {
        auth.clearSession()
        return auth.login().then(() => request(options, true))
      }
      return Promise.reject(new ApiError(body.code, body.msg, body.traceId))
    }
    return body
  })
}

function get(url, data, extra) {
  return request(Object.assign({ url, method: 'GET', data }, extra || {}))
}
function post(url, data, extra) {
  return request(Object.assign({ url, method: 'POST', data }, extra || {}))
}
function put(url, data) {
  return request({ url, method: 'PUT', data })
}

module.exports = { request, get, post, put, ApiError }
