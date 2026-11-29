// 订阅消息助手单测（Node 直接运行）：node miniprogram/tests/shop-subscribe.test.js
const assert = require('assert')
const { SUBSCRIBE_TEMPLATES, requestSubscribe } = require('../common/subscribe')

// 模板 id 为空：在 node（没有 wx）下 resolve(false) 且不 reject
requestSubscribe('purchase').then((ok) => {
  assert.strictEqual(ok, false)
  return requestSubscribe('realname')
}).then((ok) => {
  assert.strictEqual(ok, false)
  return requestSubscribe('redeem')
}).then((ok) => {
  assert.strictEqual(ok, false)
  return requestSubscribe('renew')
}).then((ok) => {
  assert.strictEqual(ok, false)
  // 未知场景也 resolve(false)
  return requestSubscribe('unknown-scene')
}).then((ok) => {
  assert.strictEqual(ok, false)
  // 四个场景的键都在
  assert.deepStrictEqual(Object.keys(SUBSCRIBE_TEMPLATES).sort(), ['purchase', 'realname', 'redeem', 'renew'])
  assert.ok(SUBSCRIBE_TEMPLATES.purchase instanceof Array)

  // 模拟 wx：模板非空时调用 wx.requestSubscribeMessage；接受 → true，拒绝 / 失败 / 抛错 → false
  SUBSCRIBE_TEMPLATES.renew.push('TMPL_RENEW_1')
  let calls = 0
  let mode = 'accept'
  global.wx = {
    requestSubscribeMessage(opts) {
      calls++
      assert.deepStrictEqual(opts.tmplIds, ['TMPL_RENEW_1'])
      if (mode === 'throw') throw new Error('boom')
      if (mode === 'fail') {
        opts.fail({ errMsg: 'requestSubscribeMessage:fail' })
        return
      }
      const res = { TMPL_RENEW_1: mode }
      opts.success(res)
    },
  }
  return requestSubscribe('renew').then((ok) => {
    assert.strictEqual(ok, true, 'accept 应为 true')
    assert.strictEqual(calls, 1)
    mode = 'reject'
    return requestSubscribe('renew')
  }).then((ok) => {
    assert.strictEqual(ok, false, 'reject 应为 false')
    mode = 'fail'
    return requestSubscribe('renew')
  }).then((ok) => {
    assert.strictEqual(ok, false, 'fail 应为 false')
    mode = 'throw'
    return requestSubscribe('renew')
  }).then((ok) => {
    assert.strictEqual(ok, false, '抛错也应 resolve(false)')
    assert.strictEqual(calls, 4)
    // 没有配置模板的场景仍不调 wx
    return requestSubscribe('purchase')
  }).then((ok) => {
    assert.strictEqual(ok, false)
    assert.strictEqual(calls, 4)
    delete global.wx
    SUBSCRIBE_TEMPLATES.renew.pop()
    console.log('subscribe tests passed')
  })
}).catch((err) => {
  console.error(err)
  process.exit(1)
})
