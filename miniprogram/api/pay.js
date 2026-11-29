// 支付能力（文档 7.2.1 #5 + 脚手架替身 POST /dev/pay/{orderNo}）。
// 后端未接微信支付期间返回替身参数（带 mock=true）：payOrder 在开发环境直接用模拟支付，不调 wx.requestPayment。
const config = require('../utils/config')
const { post, get, ApiError } = require('../utils/request')

/** POST /orders/{no}/pay → 微信支付参数 {timeStamp, nonceStr, package, signType, paySign}；5001（已支付）、5003（支付失败） */
function getPayParams(orderNo) {
  return post('/orders/' + orderNo + '/pay')
}

/** wx.requestPayment 的 Promise 封装。用户取消 → reject 且 err.cancelled === true；其他失败 reject 普通 Error。 */
function requestPayment(payParams) {
  return new Promise((resolve, reject) => {
    const p = payParams || {}
    wx.requestPayment({
      timeStamp: p.timeStamp,
      nonceStr: p.nonceStr,
      package: p.package,
      signType: p.signType || 'RSA',
      paySign: p.paySign,
      success(res) {
        resolve(res)
      },
      fail(err) {
        const msg = String((err && err.errMsg) || '')
        if (/cancel/i.test(msg)) {
          reject(Object.assign(new Error('已取消支付'), { cancelled: true }))
        } else {
          reject(Object.assign(new Error(msg || '支付失败'), { errMsg: msg }))
        }
      },
    })
  })
}

/** POST /dev/pay/{orderNo} —— 后端替身：等价于支付成功回调（仅 develop 环境使用）。 */
function devPay(orderNo) {
  return post('/dev/pay/' + orderNo, {}, { timeout: 10000 })
}

function isPayCallFailure(err) {
  return err instanceof ApiError && err.code === 5003
}

/**
 * 发起支付：取支付参数 → wx.requestPayment。
 * @param {string} orderNo
 * @param {{allowMock?: boolean}} opts allowMock 且 develop 环境时：
 *   1. 后端替身返回的参数带 mock=true —— 不调 wx.requestPayment（假参数过不了微信校验），直接 devPay；
 *   2. 真支付失败（非取消）—— devPay 兜底。
 * @returns {Promise<{paid: boolean, mocked: boolean}>}
 */
function payOrder(orderNo, opts) {
  const canMock = !!(opts && opts.allowMock) && config.envVersion === 'develop'
  const mockPay = () =>
    devPay(orderNo)
      .catch((err) => {
        // 模拟支付自身失败（如 5001 已支付）：原样抛出，不再重试
        if (err && typeof err === 'object') err.stage = 'devpay'
        throw err
      })
      .then(() => ({ paid: true, mocked: true }))
  return getPayParams(orderNo)
    .catch((err) => {
      // 取参数失败：标记来源，5003（支付调用失败）在开发环境允许走模拟支付，其余直接抛出
      if (err && typeof err === 'object') err.stage = 'params'
      throw err
    })
    .then((params) => {
      if (params && params.mock === true) {
        if (canMock) return mockPay()
        // 后端还在用替身却不在开发环境：不能拿假参数去调微信支付
        throw Object.assign(new Error('支付暂不可用，请稍后重试'), { code: 5003, stage: 'params' })
      }
      return requestPayment(params).then(() => ({ paid: true, mocked: false }))
    })
    .catch((err) => {
      if (err && err.cancelled) throw err
      if (err && err.stage === 'devpay') throw err
      const fromParams = err && err.stage === 'params'
      if (fromParams && !isPayCallFailure(err)) throw err
      if (canMock) return mockPay()
      throw err
    })
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

/** 购卡订单的「开卡完成」判定：已支付且卡实例数 ≥ 购买数量（t_order.status：0 待支付 1 已支付 2 已关闭 3 已退款）。 */
function cardsOpened(order) {
  if (!order || Number(order.status) !== 1) return false
  const cards = Array.isArray(order.cards) ? order.cards : []
  return cards.length >= (Number(order.qty) || 1)
}

/**
 * 轮询订单：每 intervalMs 调一次 GET /orders/{no}，isDone 为真立即 resolve；超次数 resolve 最后一次结果。
 * @param {string} orderNo
 * @param {{maxTimes?: number, intervalMs?: number, isDone?: (order) => boolean, onTick?: (order, times) => void}} opts
 */
function pollOrder(orderNo, opts) {
  const o = opts || {}
  const maxTimes = o.maxTimes || 8
  const intervalMs = o.intervalMs || 1000
  const isDone = typeof o.isDone === 'function' ? o.isDone : cardsOpened
  let times = 0
  let last = null
  const tick = () => {
    times++
    return getOrder(orderNo).then(
      (order) => {
        last = order
        if (o.onTick) o.onTick(order, times)
        if (isDone(order) || times >= maxTimes) return order
        return delay(intervalMs).then(tick)
      },
      (err) => {
        // 网络抖动按一次轮询计数继续；业务错误直接抛出
        if (err && err.code !== -1 && err.code !== -2) throw err
        if (o.onTick) o.onTick(null, times, err)
        if (times >= maxTimes) return last
        return delay(intervalMs).then(tick)
      },
    )
  }
  return tick()
}

/** 购卡默认版轮询（已支付且 cards.length ≥ qty）。 */
function pollOrderCards(orderNo, opts) {
  return pollOrder(orderNo, opts)
}

/** GET /orders/{no}（支付模块内部也用它刷新状态） */
function getOrder(orderNo) {
  return get('/orders/' + orderNo)
}

module.exports = { getPayParams, requestPayment, devPay, payOrder, pollOrder, pollOrderCards }
