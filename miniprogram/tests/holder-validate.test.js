// 实名字段校验单测（Node 直接运行）：node miniprogram/tests/holder-validate.test.js
const assert = require('assert')
const { isValidIdCard, isValidName, isValidMobile, isValidSmsCode } = require('../common/validate')

// 身份证：公开样例 11010519491231002X（末位 X）
assert.strictEqual(isValidIdCard('11010519491231002X'), true)
assert.strictEqual(isValidIdCard('11010519491231002x'), true, '末位小写 x 也接受')
assert.strictEqual(isValidIdCard('110105194912310021'), false, '校验位错误')
assert.strictEqual(isValidIdCard('1101051949123100'), false, '位数不对（17）')
assert.strictEqual(isValidIdCard('11010519491231002XX'), false, '位数不对（19）')
assert.strictEqual(isValidIdCard('11010519491231002A'), false, '末位非法字母')
assert.strictEqual(isValidIdCard('110105194913310024'), false, '月份 13 不合法')
assert.strictEqual(isValidIdCard('110105194902300021'), false, '2 月 30 日不合法')
assert.strictEqual(isValidIdCard(''), false)
assert.strictEqual(isValidIdCard(null), false)
assert.strictEqual(isValidIdCard(11010519491231002), false, '数字类型不接受')

// 用同一套权重算校验位，再造两个合法号码（含 18 位纯数字）
const W = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
const CODES = '10X98765432'
function withCheck(body17) {
  let sum = 0
  for (let i = 0; i < 17; i++) sum += Number(body17.charAt(i)) * W[i]
  return body17 + CODES.charAt(sum % 11)
}
const id1 = withCheck('14032119900101123')
const id2 = withCheck('14030219851212567')
assert.strictEqual(isValidIdCard(id1), true, id1)
assert.strictEqual(isValidIdCard(id2), true, id2)
assert.strictEqual(isValidIdCard(' ' + id1 + ' '), true, '去首尾空格')
assert.strictEqual(isValidIdCard(id1.slice(0, 17) + (id1.charAt(17) === '0' ? '1' : '0')), false)

// 姓名
assert.strictEqual(isValidName('张三'), true)
assert.strictEqual(isValidName('欧阳锋'), true)
assert.strictEqual(isValidName('Tom Lee'), true)
assert.strictEqual(isValidName('张·三'), true)
assert.strictEqual(isValidName('张·三丰'), true)
assert.strictEqual(isValidName('汤姆 汉克斯'), true)
assert.strictEqual(isValidName('张'), false, '1 个字')
assert.strictEqual(isValidName('张三丰123'), false, '含数字')
assert.strictEqual(isValidName(''), false)
assert.strictEqual(isValidName('   '), false)
assert.strictEqual(isValidName('张三_'), false)
assert.strictEqual(isValidName('张'.repeat(21)), false, '超过 20 个字符（21）')
assert.strictEqual(isValidName('张'.repeat(20)), true, '恰好 20 个字符')
assert.strictEqual(isValidName(null), false)

// 手机号
assert.strictEqual(isValidMobile('13800005678'), true)
assert.strictEqual(isValidMobile('2380000567'), false, '2 开头且 10 位')
assert.strictEqual(isValidMobile('1380000567'), false, '10 位')
assert.strictEqual(isValidMobile('138000056789'), false, '12 位')
assert.strictEqual(isValidMobile('1380000567a'), false, '含字母')
assert.strictEqual(isValidMobile(' 13912345678 '), true, '去首尾空格')
assert.strictEqual(isValidMobile(13800005678), true, '数字类型')
assert.strictEqual(isValidMobile(''), false)

// 验证码
assert.strictEqual(isValidSmsCode('123456'), true)
assert.strictEqual(isValidSmsCode('12345'), false)
assert.strictEqual(isValidSmsCode('12345a'), false)
assert.strictEqual(isValidSmsCode(123456), false)

console.log('validate tests passed')
