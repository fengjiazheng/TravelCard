// 兑换码工具（文档 5.2.1）：12 位，字符集 31 个字符（字母表去掉 O I L，数字去掉 0 1），4-4-4 分组展示。
// 纯函数，无 wx 依赖。

const REDEEM_CHARSET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'
const REDEEM_LENGTH = 12

/** 去空白与连字符、转大写；非字符串返回 ''。 */
function normalizeRedeemCode(input) {
  if (typeof input !== 'string') return ''
  return input.replace(/[\s\-]/g, '').toUpperCase()
}

/** 规范化后每 4 位用 - 连接（不足 12 位也按 4 位分组，剩余照排）。 */
function groupRedeemCode(code) {
  const s = normalizeRedeemCode(code)
  return s.replace(/(.{4})(?=.)/g, '$1-')
}

/** 前端只校验长度与字符集（文档 U10）：→ {valid, msg}。 */
function validateRedeemCode(code) {
  const s = normalizeRedeemCode(code)
  if (s.length !== REDEEM_LENGTH) return { valid: false, msg: '兑换码为 12 位' }
  for (let i = 0; i < s.length; i++) {
    if (REDEEM_CHARSET.indexOf(s.charAt(i)) < 0) return { valid: false, msg: '兑换码不含 O/0/I/1/L，请核对' }
  }
  return { valid: true, msg: '' }
}

/** 把整串按 4 位切成 3 组（不足补空串），用于分组输入框回填。 */
function splitRedeemCode(code) {
  const s = normalizeRedeemCode(code)
  return [s.slice(0, 4), s.slice(4, 8), s.slice(8, 12)]
}

module.exports = { REDEEM_CHARSET, REDEEM_LENGTH, normalizeRedeemCode, groupRedeemCode, validateRedeemCode, splitRedeemCode }
