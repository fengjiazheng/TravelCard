// UUID 单测（Node 直接运行）：node miniprogram/tests/shop-uuid.test.js
const assert = require('assert')
const { newRequestId } = require('../common/uuid')

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/

const a = newRequestId()
assert.ok(UUID_RE.test(a), `格式不对：${a}`)
assert.strictEqual(a.length, 36)
assert.strictEqual(a.charAt(14), '4', '版本位应为 4')
assert.ok('89ab'.includes(a.charAt(19)), '变体位应为 8/9/a/b')
const b = newRequestId()
assert.notStrictEqual(a, b, '连续两次不能相同')

// 批量：全部匹配且互不相同
const seen = new Set()
for (let i = 0; i < 2000; i++) {
  const id = newRequestId()
  assert.ok(UUID_RE.test(id), `格式不对：${id}`)
  assert.ok(!seen.has(id), '重复：' + id)
  seen.add(id)
}

console.log('uuid tests passed')
