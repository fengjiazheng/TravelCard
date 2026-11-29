// 登录态：token 存本地；需要时用微信登录换取（开发环境后端 /auth/login 用 mock code 推导 openid，可复现）。
// 开发环境（envVersion === 'develop'）用 mock:<名字>，体验版 / 正式版用 wx.login 的真实 code，后端接口不变。
const config = require('./config')

const TOKEN_KEY = 'yq.token'
const USER_KEY = 'yq.user'

function getToken() {
  return wx.getStorageSync(TOKEN_KEY) || ''
}

function setSession(token, user) {
  wx.setStorageSync(TOKEN_KEY, token)
  if (user) wx.setStorageSync(USER_KEY, JSON.stringify(user))
}

function getUser() {
  try {
    return JSON.parse(wx.getStorageSync(USER_KEY) || 'null')
  } catch (e) {
    return null
  }
}

function clearSession() {
  wx.removeStorageSync(TOKEN_KEY)
  wx.removeStorageSync(USER_KEY)
}

/**
 * 取登录凭证：开发环境（develop）用 mock code —— 后端替身按 code 推导 openid（mock:<名字> → mock_<名字>），
 * 同一个名字始终是同一个用户，联调时数据不丢；体验版 / 正式版用 wx.login 的真实 code。
 */
function getLoginCode() {
  return new Promise((resolve, reject) => {
    if (config.envVersion === 'develop') {
      resolve('mock:' + (wx.getStorageSync('yq.mockUser') || 'holder1'))
      return
    }
    if (typeof wx.login !== 'function') {
      reject(new Error('当前环境不支持微信登录'))
      return
    }
    wx.login({
      success(res) {
        if (res && res.code) resolve(res.code)
        else reject(new Error((res && res.errMsg) || '微信登录失败'))
      },
      fail() {
        reject(new Error('微信登录失败，请稍后重试'))
      },
    })
  })
}

/** 登录：mock code（开发环境）或 wx.login 的 code 换 token。 */
function login() {
  return getLoginCode()
    .then(
      (code) =>
        new Promise((resolve, reject) => {
          wx.request({
            url: config.apiBase + '/auth/login',
            method: 'POST',
            data: { code },
            success(res) {
              if (res.data && res.data.code === 0) {
                setSession(res.data.data.token, res.data.data)
                resolve(res.data.data)
              } else {
                reject(new Error((res.data && res.data.msg) || '登录失败'))
              }
            },
            fail(err) {
              reject(new Error('网络异常，请稍后重试'))
              console.error('[auth] login fail', err)
            },
          })
        }),
    )
}

/** 确保有 token；没有或已失效（2001）时自动登录一次后重试。 */
function ensureLogin() {
  if (getToken()) return Promise.resolve(getUser())
  return login()
}

module.exports = {
  TOKEN_KEY,
  getToken,
  setSession,
  getUser,
  clearSession,
  login,
  ensureLogin,
}
