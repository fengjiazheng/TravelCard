// 日期工具单测（Node 直接运行）：node miniprogram/tests/card-date.test.js
const assert = require('assert')
const d = require('../common/date')

// 文档 5.7 的两个示例
assert.strictEqual(d.addDays('2027-11-09', 365), '2028-11-08') // 未过期续费：原到期日 + 365 天
assert.strictEqual(d.addDays('2028-01-15', 364), '2029-01-13') // 已过期续费：支付日 + 364 天（共 365 天）
assert.strictEqual(d.addDays('2026-01-01', 364), '2026-12-31')
assert.strictEqual(d.addDays('2024-02-28', 365), '2025-02-27') // 闰年
assert.strictEqual(d.addDays('2027-11-09', -30), '2027-10-10') // 到期前 30 天
assert.strictEqual(d.addDays('2027-11-09', 0), '2027-11-09')
assert.strictEqual(d.addDays('', 1), '')
assert.strictEqual(d.addDays('bad', 1), '')

// diffDays / isBeforeToday
assert.strictEqual(d.diffDays('2027-11-09', '2028-11-08'), 365)
assert.strictEqual(d.diffDays('2028-11-08', '2027-11-09'), -365)
assert.strictEqual(d.isBeforeToday('2000-01-01'), true)
assert.strictEqual(d.isBeforeToday('2999-01-01'), false)
assert.strictEqual(d.isBeforeToday('2026-11-27', new Date(2026, 10, 27)), false, '今天不算早于今天')
assert.strictEqual(d.isBeforeToday('2026-11-26', new Date(2026, 10, 27)), true)

// parseDate / formatDate / todayStr / endOfDay
assert.deepStrictEqual(d.parseDate('2027-11-09'), { y: 2027, m: 11, d: 9 })
assert.deepStrictEqual(d.parseDate('2027-11-09 23:59:59'), { y: 2027, m: 11, d: 9 })
assert.strictEqual(d.parseDate('x'), null)
assert.strictEqual(d.parseDate(null), null)
assert.strictEqual(d.parseDate('2027-13-01'), null)
assert.strictEqual(d.formatDate({ y: 2027, m: 3, d: 5 }), '2027-03-05')
assert.strictEqual(d.todayStr(new Date(2026, 10, 27, 9, 30)), '2026-11-27')
assert.strictEqual(d.endOfDay('2026-12-02'), '2026-12-02 23:59:59')

// monthDayText：截止日期给人看的写法
assert.strictEqual(d.monthDayText('2027-02-25', new Date(2027, 0, 5)), '2 月 25 日')
assert.strictEqual(d.monthDayText('2028-03-01', new Date(2027, 0, 5)), '2028 年 3 月 1 日')
assert.strictEqual(d.monthDayText('2027-11-09 23:59:59', new Date(2027, 10, 1)), '11 月 9 日')
assert.strictEqual(d.monthDayText('', new Date()), '')
assert.strictEqual(d.monthDayText(null), '')
assert.strictEqual(d.monthDayText('随时'), '随时')

console.log('date tests passed')
