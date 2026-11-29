// 支付链路单测（Node 直接运行）：node miniprogram/tests/pay-order.test.js
// 覆盖：后端替身参数（mock=true）在开发环境不调 wx.requestPayment、直接 devPay；
//       真支付失败（非取消）开发环境 devPay 兜底；用户取消不兜底；devPay 自身失败不重试。
const assert = require('assert')
const config = require('../utils/config')
const { requestPayment, payOrder } = require('../api/pay')

const assertDevelop = () => assert.strictEqual(config.envVersion, 'develop')
const ORDER = 'YQ20261129000001'
let calls = []
let payParams = { mock: true, timeStamp: '1', nonceStr: 'n', package: 'prepay_id=mock_' + ORDER, signType: 'RSA', paySign: 'mock-sign' }
let devPayCode = 0
let paymentMode = 'success'
let paymentFailMsg = ''

global.wx = {
  getStorageSync() {
    return ''
  },
  request(opts) {
    calls.push({ url: opts.url, method: opts.method })
    let code = 0
    let data = {}
    if (/\/orders\/[^/]+\/pay$/.test(opts.url)) {
      data = payParams
    } else if (opts.url.indexOf('/dev/pay/') >= 0) {
      code = devPayCode
      data = null
    } else {
      throw new Error('unexpected url ' + opts.url)
    }
    opts.success({ data: { code, msg: code ? 'mock-fail' : '', data } })
  },
  requestPayment(opts) {
    calls.push({ requestPayment: opts })
    if (paymentMode === 'throw') throw new Error('requestPayment:fail errors')
    if (paymentMode === 'fail') {
      opts.fail({ errMsg: paymentFailMsg })
      return
    }
    opts.success({})
  },
}

const count = (key) => calls.filter((c) => c[key]).length

const REAL = { mock: false, timeStamp: '1', nonceStr: 'n', package: 'prepay_id=wx123', signType: 'RSA', paySign: 'real' }

function reset() {
  calls = []
  payParams = { mock: true, timeStamp: '1', nonceStr: 'n', package: 'prepay_id=mock_' + ORDER, signType: 'RSA', paySign: 'mock-sign' }
  devPayCode = 0
  paymentMode = 'success'
  paymentFailMsg = ''
}

Promise.resolve()
  .then(assertDevelop)
  // 1. 替身参数 + allowMock：不调起微信支付，直接 devPay
  .then(() => {
    reset()
    return payOrder(ORDER, { allowMock: true })
  })
  .then((r) => {
    assert.deepStrictEqual(r, { paid: true, mocked: true })
    assert.strictEqual(count('requestPayment'), 0)
    assert.strictEqual(calls.filter((c) => c.url && c.url.indexOf('/dev/pay/') >= 0).length, 1)
    // 2. 替身参数 + 不允许模拟：不调起微信支付，也不 devPay，报「支付暂不可用」
    reset()
    return payOrder(ORDER, { allowMock: false }).then(
      () => assert.fail('should reject'),
      (err) => {
        assert.strictEqual(count('requestPayment'), 0)
        assert.strictEqual(calls.filter((c) => c.url && c.url.indexOf('/dev/pay/') >= 0).length, 0)
        assert.ok(/支付暂不可用/.test(err.message))
      },
    )
  })
  // 3. 真实参数 + 支付成功
  .then(() => {
    reset()
    payParams = REAL
    return payOrder(ORDER, { allowMock: true })
  })
  .then((r) => {
    assert.deepStrictEqual(r, { paid: true, mocked: false })
    assert.strictEqual(count('requestPayment'), 1)
    // 4. 真实参数 + 微信返回失败（非取消）：devPay 兜底
    reset()
    payParams = REAL
    paymentMode = 'fail'
    paymentFailMsg = 'requestPayment:fail errors'
    return payOrder(ORDER, { allowMock: true })
  })
  .then((r) => {
    assert.deepStrictEqual(r, { paid: true, mocked: true })
    assert.strictEqual(count('requestPayment'), 1)
    // 5. wx.requestPayment 同步抛错：同样兜底
    reset()
    payParams = REAL
    paymentMode = 'throw'
    return payOrder(ORDER, { allowMock: true })
  })
  .then((r) => {
    assert.deepStrictEqual(r, { paid: true, mocked: true })
    // 6. 用户取消：不兜底，reject 且 cancelled
    reset()
    payParams = REAL
    paymentMode = 'fail'
    paymentFailMsg = 'requestPayment:fail cancel'
    return payOrder(ORDER, { allowMock: true }).then(
      () => assert.fail('should reject'),
      (err) => {
        assert.strictEqual(err.cancelled, true)
        assert.strictEqual(calls.filter((c) => c.url && c.url.indexOf('/dev/pay/') >= 0).length, 0)
      },
    )
  })
  // 7. devPay 自身失败（5001 已支付）：只调一次，错误原样抛出
  .then(() => {
    reset()
    devPayCode = 5001
    return payOrder(ORDER, { allowMock: true }).then(
      () => assert.fail('should reject'),
      (err) => {
        assert.strictEqual(err.code, 5001)
        assert.strictEqual(calls.filter((c) => c.url && c.url.indexOf('/dev/pay/') >= 0).length, 1)
      },
    )
  })
  // 8. requestPayment 的取消标记
  .then(() => {
    paymentMode = 'fail'
    paymentFailMsg = 'requestPayment:fail cancel'
    return requestPayment({}).then(
      () => assert.fail('should reject'),
      (err) => assert.strictEqual(err.cancelled, true),
    )
  })
  .then(
    () => console.log('pay-order.test: ok'),
    (err) => {
      console.error(err)
      process.exit(1)
    },
  )
