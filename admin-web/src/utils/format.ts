/** 通用格式化工具（纯函数，便于单测）。 */

/** 金额字符串（后端 BigDecimal 序列化为字符串）→ 千分位 + 两位小数，负数用 −：¥1,760,000.00 */
export function formatMoney(amount: string | number | null | undefined): string {
  if (amount === null || amount === undefined || amount === '') return '¥0.00'
  const n = typeof amount === 'number' ? amount : Number(amount)
  if (Number.isNaN(n)) return String(amount)
  const neg = n < 0
  const s = Math.abs(n).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
  return (neg ? '−¥' : '¥') + s
}

/** 脱敏卡号：只显示后 4 位 */
export function cardTail(cardNo: string | null | undefined, n = 4): string {
  if (!cardNo) return ''
  return cardNo.length <= n ? cardNo : '…' + cardNo.slice(-n)
}

/** 核销结果页 / 记录页的时间展示：YYYY-MM-DD HH:mm */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return ''
  return value.slice(0, 16)
}

export function nowText(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}
