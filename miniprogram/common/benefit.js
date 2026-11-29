// 权益展示工具（文档 U8「本卡权益」）：不可用日期（exclude_dates）兼容解析、限次文案。纯函数，无 wx 依赖。

// 固定日期的法定节假日（按开始日期 MM-DD 匹配），用于把「10-01 ~ 10-07」写成「国庆 10-01 ~ 10-07」
const FIXED_HOLIDAYS = {
  '01-01': '元旦',
  '05-01': '劳动节',
  '10-01': '国庆',
}

function pad2(n) {
  return n < 10 ? '0' + n : String(n)
}

function md(dateStr) {
  const m = /^\d{4}-(\d{1,2})-(\d{1,2})/.exec(String(dateStr || '').trim())
  return m ? pad2(parseInt(m[1], 10)) + '-' + pad2(parseInt(m[2], 10)) : ''
}

function normalizeRange(item) {
  if (item === null || item === undefined) return null
  if (typeof item === 'string') {
    const s = item.trim()
    if (!s) return null
    const parts = s.split(/\s*[~～至]\s*|\s+-\s*/)
    if (parts.length >= 2) return { start: parts[0].trim(), end: parts[1].trim() }
    return /^\d{4}-\d{1,2}-\d{1,2}$/.test(s) ? { start: s, end: s } : null
  }
  if (typeof item === 'object') {
    const start = item.start !== undefined ? item.start : (item.startDate !== undefined ? item.startDate : item.from)
    const end = item.end !== undefined ? item.end : (item.endDate !== undefined ? item.endDate : item.to)
    if (start) return { start: String(start), end: end ? String(end) : String(start) }
  }
  return null
}

/**
 * exclude_dates 兼容解析 → [{start, end}]。
 * 支持：JSON 字符串、数组；元素为 '2027-10-01'、'2027-10-01~2027-10-07'、{start, end}。
 */
function parseExcludeDates(excludeDates) {
  let raw = excludeDates
  if (raw === null || raw === undefined || raw === '') return []
  if (typeof raw === 'string') {
    const s = raw.trim()
    if (s.charAt(0) === '[') {
      try {
        raw = JSON.parse(s)
      } catch (e) {
        raw = []
      }
    } else {
      raw = s.split(/[,，;；\n]+/)
    }
  }
  if (!Array.isArray(raw)) return []
  const out = []
  raw.forEach((item) => {
    const r = normalizeRange(item)
    if (r) out.push(r)
  })
  return out
}

/** 可读文案列表：['国庆 10-01 ~ 10-07', '元旦 01-01']。 */
function formatExcludeDates(excludeDates) {
  const ranges = parseExcludeDates(excludeDates)
  const out = []
  ranges.forEach((r) => {
    const s = md(r.start)
    const e = md(r.end)
    if (!s) return
    const name = FIXED_HOLIDAYS[s] || ''
    const range = e && e !== s ? s + ' ~ ' + e : s
    out.push(name ? name + ' ' + range : range)
  })
  return out
}

/** 限次：0 / null / undefined → '不限'，否则 'N 次'。 */
function limitText(limit) {
  const n = Number(limit)
  if (!n || isNaN(n) || n <= 0) return '不限'
  return n + ' 次'
}

/** 权益类型标签：1 免票（绿）2 折扣（橙）3 免费体验（蓝）。 */
function benefitTagClass(benefitType) {
  const t = Number(benefitType)
  if (t === 1) return 'tag-green'
  if (t === 2) return 'tag-orange'
  return 'tag'
}

function benefitTagText(benefitType) {
  const t = Number(benefitType)
  if (t === 1) return '免票'
  if (t === 2) return '折扣'
  if (t === 3) return '免费体验'
  return ''
}

module.exports = { FIXED_HOLIDAYS, parseExcludeDates, formatExcludeDates, limitText, benefitTagClass, benefitTagText }
