// 默认卡选择单测（Node 直接运行）：node miniprogram/tests/card-pick.test.js
// api/card.js 只在函数体内用 wx；utils/config.js 在没有 wx 时按开发环境处理，所以 node 可以直接 require。
const assert = require('assert')
const { pickDefaultCard } = require('../api/card')

const cards = [
  { cardId: 1, status: 1, expireDate: '2027-11-09' },
  { cardId: 2, status: 1, expireDate: '2027-01-01' },
  { cardId: 3, status: 0, expireDate: '' },
  { cardId: 4, status: 2, expireDate: '2026-01-01' },
]
assert.strictEqual(pickDefaultCard(cards).cardId, 2, '有效且到期最早')
assert.strictEqual(pickDefaultCard(cards.slice(2)).cardId, 3, '没有有效卡返回第一张')
assert.strictEqual(pickDefaultCard([{ cardId: 9, status: 3 }, { cardId: 8, status: 1 }]).cardId, 8)
assert.strictEqual(pickDefaultCard([]), null)
assert.strictEqual(pickDefaultCard(null), null)
assert.strictEqual(pickDefaultCard('x'), null)
assert.strictEqual(pickDefaultCard([{ cardId: 1, status: '1', expireDate: '2028-01-01' }, { cardId: 2, status: 1 }]).cardId, 1, '字符串状态码；空到期日排最后')
assert.strictEqual(pickDefaultCard([{ cardId: 1, status: 1 }, { cardId: 2, status: 1 }]).cardId, 1, '到期日都为空取第一张')

console.log('pick tests passed')
