// 实名字段校验（文档 5.4.1）。纯函数，无 wx 依赖。

const ID_WEIGHTS = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
const ID_CHECK_CODES = '10X98765432'
// 汉字、字母、空格与「·」（中文名间隔号及其常见变体）
const NAME_RE = /^[一-龥A-Za-z·‧•・ ]+$/
const MOBILE_RE = /^1\d{10}$/

function isValidDatePart(y, m, d) {
  if (m < 1 || m > 12 || d < 1) return false
  const daysInMonth = [31, (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0 ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
  return d <= daysInMonth[m - 1]
}

/**
 * 18 位身份证：前 17 位数字、末位数字或 X/x；校验位按 ISO 7064 MOD 11-2。
 * 另校验出生日期段（年 1900~当年、月日合法）。
 */
function isValidIdCard(v) {
  if (typeof v !== 'string') return false
  const s = v.trim().toUpperCase()
  if (!/^\d{17}[\dX]$/.test(s)) return false
  const year = parseInt(s.slice(6, 10), 10)
  const month = parseInt(s.slice(10, 12), 10)
  const day = parseInt(s.slice(12, 14), 10)
  if (year < 1900 || !isValidDatePart(year, month, day)) return false
  let sum = 0
  for (let i = 0; i < 17; i++) sum += (s.charCodeAt(i) - 48) * ID_WEIGHTS[i]
  return ID_CHECK_CODES.charAt(sum % 11) === s.charAt(17)
}

/** 姓名：去首尾空格后 2~20 个字符；只允许汉字、字母、空格与「·」。 */
function isValidName(v) {
  if (typeof v !== 'string') return false
  const s = v.trim()
  if (s.length < 2 || s.length > 20) return false
  return NAME_RE.test(s)
}

/** 手机号：11 位、1 开头。 */
function isValidMobile(v) {
  if (typeof v !== 'string' && typeof v !== 'number') return false
  return MOBILE_RE.test(String(v).trim())
}

/** 6 位数字短信验证码。 */
function isValidSmsCode(v) {
  return typeof v === 'string' && /^\d{6}$/.test(v)
}

module.exports = { isValidIdCard, isValidName, isValidMobile, isValidSmsCode }
