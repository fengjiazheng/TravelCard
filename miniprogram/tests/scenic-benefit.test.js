// 权益展示工具单测（Node 直接运行）：node miniprogram/tests/scenic-benefit.test.js
const assert = require('assert')
const { parseExcludeDates, formatExcludeDates, limitText, benefitTagClass, benefitTagText } = require('../common/benefit')

// exclude_dates 兼容解析
assert.deepStrictEqual(parseExcludeDates(null), [])
assert.deepStrictEqual(parseExcludeDates(''), [])
assert.deepStrictEqual(parseExcludeDates('[]'), [])
assert.deepStrictEqual(parseExcludeDates('[{"start":"2027-10-01","end":"2027-10-07"}]'), [{ start: '2027-10-01', end: '2027-10-07' }])
assert.deepStrictEqual(parseExcludeDates('["2027-01-01"]'), [{ start: '2027-01-01', end: '2027-01-01' }])
assert.deepStrictEqual(parseExcludeDates(['2027-10-01~2027-10-07', '2027-05-01']), [
  { start: '2027-10-01', end: '2027-10-07' },
  { start: '2027-05-01', end: '2027-05-01' },
])
assert.deepStrictEqual(parseExcludeDates([{ startDate: '2027-10-01', endDate: '2027-10-07' }, { start: '2027-01-01' }]), [
  { start: '2027-10-01', end: '2027-10-07' },
  { start: '2027-01-01', end: '2027-01-01' },
])
assert.deepStrictEqual(parseExcludeDates('2027-10-01,2027-10-02'), [
  { start: '2027-10-01', end: '2027-10-01' },
  { start: '2027-10-02', end: '2027-10-02' },
])
assert.deepStrictEqual(parseExcludeDates({ bad: 1 }), [])

// 可读文案
assert.deepStrictEqual(formatExcludeDates('[{"start":"2027-10-01","end":"2027-10-07"}]'), ['国庆 10-01 ~ 10-07'])
assert.deepStrictEqual(formatExcludeDates(['2027-01-01']), ['元旦 01-01'])
assert.deepStrictEqual(formatExcludeDates(['2027-05-01 ~ 2027-05-03']), ['劳动节 05-01 ~ 05-03'])
assert.deepStrictEqual(formatExcludeDates(['2027-06-12']), ['06-12'], '非固定节日不写名字')
assert.deepStrictEqual(formatExcludeDates(''), [])

// 限次
assert.strictEqual(limitText(1), '1 次')
assert.strictEqual(limitText(12), '12 次')
assert.strictEqual(limitText(0), '不限')
assert.strictEqual(limitText(null), '不限')
assert.strictEqual(limitText(undefined), '不限')

// 标签
assert.strictEqual(benefitTagClass(1), 'tag-green')
assert.strictEqual(benefitTagClass(2), 'tag-orange')
assert.strictEqual(benefitTagClass(3), 'tag')
assert.strictEqual(benefitTagText(1), '免票')
assert.strictEqual(benefitTagText(2), '折扣')
assert.strictEqual(benefitTagText(3), '免费体验')
assert.strictEqual(benefitTagText(9), '')

console.log('benefit tests passed')
