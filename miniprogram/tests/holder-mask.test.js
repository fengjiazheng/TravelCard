// 脱敏单测（Node 直接运行）：node miniprogram/tests/holder-mask.test.js
const assert = require('assert')
const { maskName, maskIdCard, maskMobile, COMPOUND_SURNAMES } = require('../common/mask')

// 姓名
assert.strictEqual(maskName('张三'), '张*')
assert.strictEqual(maskName('张三丰'), '张**')
assert.strictEqual(maskName('欧阳锋'), '欧阳*')
assert.strictEqual(maskName('司马'), '司马') // 复姓两字，没有可遮的部分
assert.strictEqual(maskName('汤姆 汉克斯'), '汤* 汉**') // 外国人名各段分别处理
assert.strictEqual(maskName('  李四  '), '李*') // 去首尾空格
assert.strictEqual(maskName('张·三'), '张**')
assert.strictEqual(maskName(''), '')
assert.strictEqual(maskName(null), '')
assert.strictEqual(maskName(undefined), '')
assert.strictEqual(maskName('王'), '王')
// 复姓表至少包含这些
;['欧阳', '司马', '诸葛', '上官', '东方', '公孙', '慕容', '司徒', '西门', '南宫', '夏侯', '令狐', '宇文', '尉迟', '皇甫', '长孙', '轩辕', '独孤'].forEach((c) => {
  assert.ok(COMPOUND_SURNAMES.includes(c), '复姓表应含 ' + c)
})

// 身份证
assert.strictEqual(maskIdCard('140321199001011234'), '1403**********1234')
assert.strictEqual(maskIdCard('14032119900101123X'), '1403**********123X')
assert.strictEqual(maskIdCard('123456'), '1****6') // 长度不足：首尾各 1 位
assert.strictEqual(maskIdCard('12345'), '1***5')
assert.strictEqual(maskIdCard('12'), '**')
assert.strictEqual(maskIdCard('1'), '*')
assert.strictEqual(maskIdCard(''), '')
assert.strictEqual(maskIdCard(null), '')
assert.strictEqual(maskName('张三').length, 2)

// 手机号
assert.strictEqual(maskMobile('13800005678'), '138****5678')
assert.strictEqual(maskMobile('1380005678'), '138****5678') // 10 位也保留前 3 后 4
assert.strictEqual(maskMobile('123456'), '******') // 不足 7 位全遮
assert.strictEqual(maskMobile(''), '')
assert.strictEqual(maskMobile(null), '')
assert.strictEqual(maskMobile(13800005678), '138****5678')

console.log('mask tests passed')
