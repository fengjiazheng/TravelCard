// U12 客服与常见问题：文档 4.1 U12。客服电话（wx.makePhoneCall）、在线客服（button open-type="contact"）、折叠式 FAQ（文案在 faq-data.js）。
const faqs = require('./faq-data')
const { SERVICE_PHONE, SERVICE_HOURS } = require('../../common/enums')
const { toast } = require('../../common/ui')

Page({
  data: {
    servicePhone: SERVICE_PHONE,
    serviceHours: SERVICE_HOURS,
    faqs: faqs.map((f, i) => ({ idx: i, q: f.q, a: f.a })),
    openIndex: -1,
  },

  toggle(e) {
    const idx = Number(e.currentTarget.dataset.idx)
    this.setData({ openIndex: this.data.openIndex === idx ? -1 : idx })
  },

  call() {
    wx.makePhoneCall({ phoneNumber: SERVICE_PHONE, fail: () => toast('暂无法拨打电话') })
  },

  onContact() {},
})
