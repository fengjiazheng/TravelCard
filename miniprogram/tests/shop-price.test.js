// 金额 / 价格规则单测（Node 直接运行）：node miniprogram/tests/shop-price.test.js
const assert = require('assert')
const { toCents, centsToYuan, calcPayAmount, unionLowestPrice, findPriceRule, priceRuleIdOf, priceOfChannel } = require('../common/price')

// toCents
assert.strictEqual(toCents('98.00'), 9800)
assert.strictEqual(toCents(98), 9800)
assert.strictEqual(toCents('0.01'), 1)
assert.strictEqual(toCents('1,760,000.00'), 176000000)
assert.strictEqual(toCents('0.1'), 10)
assert.strictEqual(toCents('12.345'), 1235) // 第三位四舍五入到分
assert.strictEqual(toCents('-3860.00'), -386000)
assert.strictEqual(toCents(''), 0)
assert.strictEqual(toCents(null), 0)
assert.strictEqual(toCents(undefined), 0)
assert.strictEqual(toCents('abc'), 0)

// centsToYuan
assert.strictEqual(centsToYuan(9800), '98.00')
assert.strictEqual(centsToYuan(1), '0.01')
assert.strictEqual(centsToYuan(-386000), '-3860.00')
assert.strictEqual(centsToYuan(176000000), '1760000.00')
assert.strictEqual(centsToYuan('9800'), '98.00')

// calcPayAmount
assert.strictEqual(calcPayAmount('49.00', 2), '98.00')
assert.strictEqual(calcPayAmount('98.00', 1), '98.00')
assert.strictEqual(calcPayAmount('98.00', 0), '0.00')
assert.strictEqual(calcPayAmount(98, 2), '196.00')

// unionLowestPrice
const prices = [
  { channelType: 2, price: '98.00', note: '' },
  { channelType: 1, price: '93.00', note: '不足 1 万张' },
  { channelType: 1, price: '88.00', note: '≥1 万张' },
  { channelType: 3, price: '49.00', note: '限 3,000 张' },
]
assert.strictEqual(unionLowestPrice(prices), prices[2])
assert.strictEqual(unionLowestPrice([{ channelType: 2, price: '98.00' }]), null)
assert.strictEqual(unionLowestPrice([]), null)
assert.strictEqual(unionLowestPrice(null), null)
assert.strictEqual(unionLowestPrice([{ channelType: '1', price: 93 }, { channelType: 1, price: '88.5' }]).price, '88.5')

// findPriceRule：三种匹配路径
assert.strictEqual(findPriceRule(prices, '', 2), prices[0]) // 按 channelType
assert.strictEqual(findPriceRule(prices, undefined, 3), prices[3])
assert.strictEqual(findPriceRule([{ id: 7, channelType: 2, price: '98.00' }, { id: 8, channelType: 1, price: '88.00' }], '8', 2).id, 8) // 按 id（字符串比较）
assert.strictEqual(findPriceRule([{ priceRuleId: 9, channelType: 2, price: '98.00' }], 9).price, '98.00') // priceRuleId 字段名
assert.strictEqual(findPriceRule([{ ruleId: 3, channelType: 1, price: '88.00' }], 3).price, '88.00') // ruleId 字段名
// id 匹配不到 → 回退到 channelType
assert.strictEqual(findPriceRule(prices, 999, 3), prices[3])
// 都匹配不到 → null
assert.strictEqual(findPriceRule(prices, 999, 9), null)
assert.strictEqual(findPriceRule(null, 1, 2), null)
assert.strictEqual(findPriceRule(prices), null)

// priceRuleIdOf
assert.strictEqual(priceRuleIdOf({ id: 1 }), 1)
assert.strictEqual(priceRuleIdOf({ priceRuleId: 2 }), 2)
assert.strictEqual(priceRuleIdOf({ ruleId: 3 }), 3)
assert.strictEqual(priceRuleIdOf({ id: null, priceRuleId: 4 }), 4)
assert.strictEqual(priceRuleIdOf({}), '')
assert.strictEqual(priceRuleIdOf(null), '')

// priceOfChannel
assert.strictEqual(priceOfChannel(prices, 2).price, '98.00')
assert.strictEqual(priceOfChannel(prices, 4), null)

console.log('price tests passed')
