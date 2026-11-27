// 纯函数单测（Node 直接运行）：node miniprogram/tests/format.test.js
const assert = require('assert')
const { formatMoney, formatDateTime, maskCardNo } = require('../utils/format')

assert.strictEqual(formatMoney('1760000.00'), '¥1,760,000.00')
assert.strictEqual(formatMoney('98'), '¥98.00')
assert.strictEqual(formatMoney('-3860.00'), '−¥3,860.00')
assert.strictEqual(formatMoney(null), '¥0.00')
assert.strictEqual(formatDateTime('2026-11-26 09:12:33'), '2026-11-26 09:12')
assert.strictEqual(maskCardNo('YQ2600001234'), '…1234')

console.log('format tests passed')
