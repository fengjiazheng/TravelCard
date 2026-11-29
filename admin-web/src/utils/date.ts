/** 日期 / 时间工具（纯函数，Asia/Shanghai 口径下按本地时间格式化）。 */

const pad = (n: number) => String(n).padStart(2, '0')

/** YYYY-MM-DD */
export function formatDate(d: Date): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

/** YYYY-MM-DD HH:mm:ss（接口时间格式） */
export function formatDateTimeFull(d: Date): string {
  return `${formatDate(d)} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

/** YYYY-MM-DD HH:mm（展示） */
export function formatDateTimeMinute(d: Date): string {
  return `${formatDate(d)} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** YYYY-MM */
export function formatMonth(d: Date = new Date()): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}`
}

export function addDays(d: Date, n: number): Date {
  const r = new Date(d)
  r.setDate(r.getDate() + n)
  return r
}

export function startOfDay(d: Date): Date {
  const r = new Date(d)
  r.setHours(0, 0, 0, 0)
  return r
}

export function endOfDay(d: Date): Date {
  const r = new Date(d)
  r.setHours(23, 59, 59, 999)
  return r
}

type RangeValue = Date | string | number | null | undefined

/** [start, end] → { startTime, endTime }（YYYY-MM-DD HH:mm:ss）；接受 Date 或 el-date-picker 的字符串 / 时间戳 */
export function rangeToDateTime(range: [RangeValue, RangeValue] | null | undefined): { startTime?: string; endTime?: string } {
  if (!range || !range[0] || !range[1]) return {}
  const toDate = (v: RangeValue): Date => {
    if (v instanceof Date) return v
    if (typeof v === 'number') return new Date(v)
    return new Date(String(v).replace(' ', 'T'))
  }
  const s = toDate(range[0])
  const e = toDate(range[1])
  if (Number.isNaN(s.getTime()) || Number.isNaN(e.getTime())) return {}
  return { startTime: formatDateTimeFull(s), endTime: formatDateTimeFull(e) }
}

/** 次年 3 月 31 日（兑换码默认截止） */
export function nextMarch31(from: Date = new Date()): string {
  return `${from.getFullYear() + 1}-03-31`
}

/** 文件名里的导出时间：YYYYMMDDHHmm */
export function fileStamp(d: Date = new Date()): string {
  return `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}${pad(d.getHours())}${pad(d.getMinutes())}`
}
