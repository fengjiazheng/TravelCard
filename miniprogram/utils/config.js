// 环境配置。开发时后端默认跑在 http://localhost:18080，
// 微信开发者工具需勾选「不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书」。
const ENV = {
  develop: {
    apiBase: 'http://localhost:18080/api/v1',
    // 工会团购 H5 入口（web-view 地址）；开发时对应 h5-union 的 dev server
    unionH5Base: 'http://localhost:5175/gh/',
  },
  trial: {
    apiBase: 'https://card.xxx.com/api/v1',
    unionH5Base: 'https://card.xxx.com/gh/',
  },
  release: {
    apiBase: 'https://card.xxx.com/api/v1',
    unionH5Base: 'https://card.xxx.com/gh/',
  },
}

// typeof wx 判断是为了 node 单测也能 require 本文件（没有 wx 时按开发环境处理）
const info = typeof wx !== 'undefined' && wx.getAccountInfoSync ? wx.getAccountInfoSync() : { miniProgram: { envVersion: 'develop' } }
const envVersion = (info && info.miniProgram && info.miniProgram.envVersion) || 'develop'

module.exports = {
  envVersion,
  apiBase: (ENV[envVersion] || ENV.develop).apiBase,
  unionH5Base: (ENV[envVersion] || ENV.develop).unionH5Base,
  // 有效期天数（含起算当日）
  VALID_DAYS: 365,
}
