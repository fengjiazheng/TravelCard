// 日期工具（纯函数，无 wx 依赖）。续费预估（文档 5.7）与实名期限展示用。
// 日期一律 'YYYY-MM-DD'，时间 'YYYY-MM-DD HH:mm:ss'；按本地时间（Asia/Shanghai）计算。

const DAY_MS = 24 * 60 * 60 * 1000

function pad2(n) {
  return n < 10 ? '0' + n : String(n)
}

/** 'YYYY-MM-DD' / 'YYYY-MM-DD HH:mm:ss' / Date → {y, m, d}；无法解析返回 null。 */
function parseDate(value) {
  if (value instanceof Date) return isNaN(value.getTime()) ? null : { y: value.getFullYear(), m: value.getMonth() + 1, d: value.getDate() }
  if (typeof value !== 'string') return null
  const m = /^(\d{4})-(\d{1,2})-(\d{1,2})/.exec(value.trim())
  if (!m) return null
  const y = parseInt(m[1], 10)
  const mo = parseInt(m[2], 10)
  const d = parseInt(m[3], 10)
  if (mo < 1 || mo > 12 || d < 1 || d > 31) return null
  return { y, m: mo, d }
}

function formatDate(dt) {
  return dt.y + '-' + pad2(dt.m) + '-' + pad2(dt.d)
}

/** 今天的 'YYYY-MM-DD'（本地时间）。 */
function todayStr(now) {
  const d = now instanceof Date ? now : new Date()
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate())
}

/** 日期加减 n 天：addDays('2027-11-09', 365) → '2028-11-08'。用 UTC 算术避免夏令时 / 时区跳变。 */
function addDays(dateStr, n) {
  const p = parseDate(dateStr)
  if (!p) return ''
  const t = Date.UTC(p.y, p.m - 1, p.d) + Math.round(Number(n) || 0) * DAY_MS
  const dt = new Date(t)
  return dt.getUTCFullYear() + '-' + pad2(dt.getUTCMonth() + 1) + '-' + pad2(dt.getUTCDate())
}

/** 两个日期相差天数（b - a）。 */
function diffDays(a, b) {
  const pa = parseDate(a)
  const pb = parseDate(b)
  if (!pa || !pb) return NaN
  return Math.round((Date.UTC(pb.y, pb.m - 1, pb.d) - Date.UTC(pa.y, pa.m - 1, pa.d)) / DAY_MS)
}

/** dateStr（YYYY-MM-DD）是否早于今天。 */
function isBeforeToday(dateStr, now) {
  const diff = diffDays(todayStr(now), dateStr)
  return !isNaN(diff) && diff < 0
}

/** 'YYYY-MM-DD' → 'YYYY-MM-DD 23:59:59' */
function endOfDay(dateStr) {
  const p = parseDate(dateStr)
  return p ? formatDate(p) + ' 23:59:59' : ''
}

/**
 * 截止日期给人看的写法：'2027-02-25' → '2 月 25 日'；不是今年 → '2028 年 3 月 1 日'。
 * 解析不了或有值但非日期时原样返回，空值返回空串。
 */
function monthDayText(value, now) {
  if (value === undefined || value === null || value === '') return ''
  const p = parseDate(value)
  if (!p) return String(value)
  const thisYear = parseDate(todayStr(now))
  return (thisYear && p.y !== thisYear.y ? p.y + ' 年 ' : '') + p.m + ' 月 ' + p.d + ' 日'
}

module.exports = { parseDate, formatDate, todayStr, addDays, diffDays, isBeforeToday, endOfDay, monthDayText }
