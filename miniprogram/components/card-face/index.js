// 卡面（整套界面唯一放大的地方，DESIGN.md 3.4）：首页、卡包、续费页共用。
// 券门用 CSS 画，山脊线用内联 SVG 的 background-image，不引入图片文件。
Component({
  properties: {
    productName: { type: String, value: '阳泉文旅权益年卡' },
    benefitText: { type: String, value: '' },
    // 第三行二选一：有效期（lineLabel + lineValue）或未购卡时的价格（price，招牌大字，¥ 小、数字大）
    lineLabel: { type: String, value: '' },
    lineValue: { type: String, value: '' },
    price: { type: String, value: '' },
    unit: { type: String, value: '/ 年' },
    cardNo: { type: String, value: '' },
    compact: { type: Boolean, value: false },
  },
})
