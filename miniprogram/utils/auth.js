// 登录态：token 存本地；需要时用 mock 微信登录换取（后端 /auth/login 用 code 推导 openid，可复现）。
// 真实环境把 login() 里的 code 换成 wx.login() 的 code 即可，后端接口不变。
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

/** 用 mock code 登录（开发联调）。真实环境改用 wx.login 拿 code。 */
function login() {
  return new Promise((resolve, reject) => {
    const mockCode = 'mock:' + (wx.getStorageSync('yq.mockUser') || 'holder1')
    wx.request({
      url: config.apiBase + '/auth/login',
      method: 'POST',
      data: { code: mockCode },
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
  })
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
