// 工会团购说明弹层（U1 / U2 共用）。
// 文档默认用 web-view 打开工会 H5（G0），但需要配置业务域名且 app.json 需新增 web-view 页面；
// 按文档允许的降级方案：页内底部弹层展示说明 + 二维码 + 复制链接，提示长按识别或到浏览器打开。
const config = require('../../utils/config')

Component({
  properties: {
    show: { type: Boolean, value: false },
  },

  data: {
    url: config.unionH5Base,
  },

  methods: {
    close() {
      this.triggerEvent('close')
    },
    noop() {},
    copy() {
      const url = this.data.url
      wx.setClipboardData({
        data: url,
        success() {
          wx.showToast({ title: '链接已复制，可到浏览器打开', icon: 'none' })
        },
      })
    },
  },
})
