// 小程序入口。全局状态放在 globalData；页面通过 getApp() 读取。
// 后端地址在 utils/config.js 里配置（开发环境走本地 18080，需在微信开发者工具里勾选「不校验合法域名」）。
App({
  globalData: {
    // 当前展示的卡 id（多卡时切换）
    currentCardId: null,
    // 持卡人信息（登录后填充）
    userInfo: null,
  },

  onLaunch() {
    // 启动时恢复登录态（utils/auth.js 的 ensureLogin 会在需要时自动重新登录）
  },
})
