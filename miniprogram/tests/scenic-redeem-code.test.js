// 兑换码工具单测（Node 直接运行）：node miniprogram/tests/scenic-redeem-code.test.js
const assert = require('assert')
const { REDEEM_CHARSET, normalizeRedeemCode, groupRedeemCode, validateRedeemCode, splitRedeemCode } = require('../common/redeem-code')

assert.strictEqual(REDEEM_CHARSET.length, 31)
assert.strictEqual(REDEEM_CHARSET, 'ABCDEFGHJKMNPQRSTUVWXYZ23456789')
;['O', 'I', 'L', '0', '1'].forEach((c) => assert.ok(!REDEEM_CHARSET.includes(c), '字符集不应含 ' + c))

assert.strictEqual(normalizeRedeemCode('k7m2 9xqa-3bfd'), 'K7M29XQA3BFD')
assert.strictEqual(normalizeRedeemCode(' K7M2-\t9XQA 3BFD\n'), 'K7M29XQA3BFD')
assert.strictEqual(normalizeRedeemCode(''), '')
assert.strictEqual(normalizeRedeemCode(null), '')
assert.strictEqual(normalizeRedeemCode(123), '')

assert.strictEqual(groupRedeemCode('K7M29XQA3BFD'), 'K7M2-9XQA-3BFD')
assert.strictEqual(groupRedeemCode('k7m29xqa3bfd'), 'K7M2-9XQA-3BFD', '先规范化再分组')
assert.strictEqual(groupRedeemCode('K7M29XQA'), 'K7M2-9XQA', '不足 12 位剩余照排')
assert.strictEqual(groupRedeemCode('K7M29'), 'K7M2-9')
assert.strictEqual(groupRedeemCode(''), '')

assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BFD'), { valid: true, msg: '' })
assert.deepStrictEqual(validateRedeemCode('k7m2-9xqa-3bfd'), { valid: true, msg: '' })
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BF0'), { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }, '含 0')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BFO'), { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }, '含 O')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BFI'), { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }, '含 I')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BF1'), { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }, '含 1')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BFL'), { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }, '含 L')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BF'), { valid: false, msg: '兑换码为 12 位' }, '长度 11')
assert.deepStrictEqual(validateRedeemCode('K7M29XQA3BFDA'), { valid: false, msg: '兑换码为 12 位' }, '长度 13')
assert.deepStrictEqual(validateRedeemCode(''), { valid: false, msg: '兑换码为 12 位' })
// 长度不对优先提示长度（含非法字符但长度不对时）
assert.strictEqual(validateRedeemCode('K7M29XQA3B0').msg, '兑换码为 12 位')

assert.deepStrictEqual(splitRedeemCode('K7M29XQA3BFD'), ['K7M2', '9XQA', '3BFD'])
assert.deepStrictEqual(splitRedeemCode('K7M29'), ['K7M2', '9', ''])
assert.deepStrictEqual(splitRedeemCode(''), ['', '', ''])

console.log('redeem-code tests passed')
