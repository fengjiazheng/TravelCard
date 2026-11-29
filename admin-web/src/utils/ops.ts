/**
 * 核销 / 结算 / 工会 / 平台侧的状态文案与工具（文档 1.5 状态与枚举总表、5.9 结算与封顶）。
 */
import { addDays, endOfDay, formatDate, formatDateTimeFull, startOfDay } from './date'
import type { AdminRole } from './roles'
import type { TagType } from './trade'

export type { TagType }

export function textOf(map: Record<number, string>, v: number | null | undefined): string {
  if (v === undefined || v === null) return '—'
  return map[v] ?? String(v)
}

/** 核销方式 verify_type：1 扫码 ｜ 2 手输卡号 ｜ 3 后台补录 */
export function verifyTypeText(v: number | null | undefined): string {
  return textOf({ 1: '扫码', 2: '手输卡号', 3: '后台补录' }, v)
}
/** 核销记录状态：1 有效 ｜ 2 已撤销 */
export function recordStatusText(v: number | null | undefined): string {
  return textOf({ 1: '有效', 2: '已撤销' }, v)
}
/** 逐笔复核 settle_exclude：0 计费 ｜ 1 不计费 */
export function settleExcludeText(v: number | null | undefined): string {
  return textOf({ 0: '计费', 1: '不计费' }, v)
}
/** 结算单状态：0 草稿 ｜ 1 待确认 ｜ 2 已确认 ｜ 3 已付款 ｜ 4 有异议 */
export function statementStatusText(v: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  return textOf({ 0: '草稿', 1: '待确认', 2: '已确认', 3: '已付款', 4: '有异议' }, v)
}
export function statementStatusTagType(v: number | null | undefined): TagType {
  if (v === 1) return 'warning'
  if (v === 2) return 'primary'
  if (v === 3) return 'success'
  if (v === 4) return 'danger'
  return 'info'
}
/** 结算明细类型：1 核销明细 ｜ 2 红字冲减 ｜ 3 封顶核减 */
export function itemTypeText(v: number | null | undefined): string {
  return textOf({ 1: '核销明细', 2: '红字冲减', 3: '封顶核减' }, v)
}
/** 核销端角色：1 检票员 ｜ 2 景区管理员 */
export function verifyRoleText(v: number | null | undefined): string {
  return textOf({ 1: '检票员', 2: '景区管理员' }, v)
}
/** 商户类型：1 景区（本期只有景区） */
export function merchantTypeText(v: number | null | undefined): string {
  return textOf({ 1: '景区', 2: '餐饮', 3: '住宿', 4: '娱乐', 5: '购物' }, v)
}
/** 权益类型：1 免首道门票 ｜ 2 折扣 ｜ 3 免费体验 */
export function benefitTypeText(v: number | null | undefined): string {
  return textOf({ 1: '免首道门票', 2: '折扣', 3: '免费体验' }, v)
}
/** 兑换码状态：0 未使用 ｜ 1 已使用 ｜ 2 已作废 */
export function redeemStatusText(v: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  return textOf({ 0: '未使用', 1: '已使用', 2: '已作废' }, v)
}
/** 团购单状态：0 待提交 ｜ 1 待付款 ｜ 2 执行中 ｜ 3 已完成 ｜ 4 已取消 */
export function channelOrderStatusText(v: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  return textOf({ 0: '待提交', 1: '待付款', 2: '执行中', 3: '已完成', 4: '已取消' }, v)
}
export function channelOrderStatusTagType(v: number | null | undefined): TagType {
  if (v === 2) return 'primary'
  if (v === 3) return 'success'
  if (v === 4) return 'info'
  return 'warning'
}
/** 团购单付款状态：0 待付款 ｜ 1 已确认 */
export function payStatusText(v: number | null | undefined): string {
  return textOf({ 0: '待付款', 1: '已确认' }, v)
}
/** 发放模式 deliver_mode：1 兑换码 ｜ 2 名单开卡 */
export function deliverModeText(v: number | null | undefined): string {
  return textOf({ 1: '兑换码', 2: '名单开卡' }, v)
}
/** 团购单来源：1 工会 H5 自助下单 ｜ 2 运营后台代下单 */
export function sourceText(v: number | null | undefined): string {
  return textOf({ 1: '工会 H5 自助下单', 2: '运营后台代下单' }, v)
}
/** 渠道单位类型：1 工会 ｜ 2 企业 ｜ 3 学校 ｜ 4 社区 */
export function unitTypeText(v: number | null | undefined): string {
  return textOf({ 1: '工会', 2: '企业', 3: '学校', 4: '社区' }, v)
}
/** 启停：1 启用 ｜ 0 停用 */
export function onOffText(v: number | boolean | null | undefined, on = '启用', off = '停用'): string {
  if (v === undefined || v === null) return '—'
  return v === 1 || v === true ? on : off
}

export interface Option<T = number> {
  value: T
  label: string
}

export const VERIFY_TYPE_OPTIONS: Option[] = [
  { value: 1, label: '扫码' },
  { value: 2, label: '手输卡号' },
  { value: 3, label: '后台补录' },
]
export const RECORD_STATUS_OPTIONS: Option[] = [
  { value: 1, label: '有效' },
  { value: 2, label: '已撤销' },
]
export const SETTLE_EXCLUDE_OPTIONS: Option[] = [
  { value: 0, label: '计费' },
  { value: 1, label: '不计费' },
]
export const STATEMENT_STATUS_OPTIONS: Option[] = [
  { value: 0, label: '草稿' },
  { value: 1, label: '待确认' },
  { value: 2, label: '已确认' },
  { value: 3, label: '已付款' },
  { value: 4, label: '有异议' },
]
export const VERIFY_ROLE_OPTIONS: Option[] = [
  { value: 1, label: '检票员' },
  { value: 2, label: '景区管理员' },
]
export const BENEFIT_TYPE_OPTIONS: Option[] = [
  { value: 1, label: '免首道门票' },
  { value: 2, label: '折扣' },
  { value: 3, label: '免费体验' },
]
export const MERCHANT_TIER_OPTIONS: Option<string>[] = [
  { value: 'A', label: 'A 档' },
  { value: 'B', label: 'B 档' },
  { value: 'C', label: 'C 档' },
  { value: 'D', label: 'D 档' },
]
export const UNIT_TYPE_OPTIONS: Option[] = [
  { value: 1, label: '工会' },
  { value: 2, label: '企业' },
  { value: 3, label: '学校' },
  { value: 4, label: '社区' },
]
export const DELIVER_MODE_OPTIONS: Option[] = [
  { value: 1, label: '兑换码' },
  { value: 2, label: '名单开卡' },
]

export type SettleAction = 'detail' | 'export' | 'cap' | 'pay' | 'objections' | 'review' | 'regenerate'

/**
 * 结算单在当前状态下、当前角色可做的操作（文档 B9 的状态 × 角色表）。
 * 所有角色都能查看明细 / 导出；财务 / 超管：草稿可「确认封顶核减并发出」、已确认可「登记付款」；
 * 运营 / 超管：有异议可「红字冲减重出单」。
 */
export function settleActions(status: number | null | undefined, role: AdminRole | null): SettleAction[] {
  const actions: SettleAction[] = ['detail', 'export']
  const isFinance = role === 'FINANCE' || role === 'SUPER_ADMIN'
  const isOperator = role === 'OPERATOR' || role === 'SUPER_ADMIN'
  if (status === 0 && isFinance) actions.push('cap')
  if (status === 2 && isFinance) actions.push('pay')
  if (status === 4) {
    actions.push('objections', 'review')
    if (isOperator) actions.push('regenerate')
  }
  return actions
}

export const SETTLE_ACTION_LABELS: Record<SettleAction, string> = {
  detail: '查看明细',
  export: '导出明细',
  cap: '确认封顶核减并发出',
  pay: '登记付款',
  objections: '查看异议记录',
  review: '去核销记录逐笔复核',
  regenerate: '红字冲减重出单',
}

/* ---------- 金额（字符串精确运算，不用浮点） ---------- */

/** '−¥3,860.00' / '-3860.00' / '-3860' → 整数分；非法 → 0 */
export function toCents(v: string | number | null | undefined): number {
  if (v === null || v === undefined || v === '') return 0
  const s = String(v).replace(/[¥,\s]/g, '').replace('−', '-')
  const n = Number(s)
  if (!Number.isFinite(n)) return 0
  return Math.round(n * 100)
}

/** 整数分 → '1234.56' */
export function centsToAmount(cents: number): string {
  const neg = cents < 0 ? '-' : ''
  const abs = Math.abs(cents)
  return `${neg}${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`
}

export interface SettleTotals {
  verifyCount: number
  unitPrices: string[]
  countAmount: string
  adjustAmount: string
  capDeduction: string
  payableAmount: string
}

/** 结算单合计：按次合计 − 红字 − 封顶 = 应结合计（金额按整数分求和） */
export function settleTotals(
  statements: Array<{ verifyCount?: number; unitPrice?: string; countAmount?: string; adjustAmount?: string; capDeduction?: string; payableAmount?: string }> | null | undefined,
): SettleTotals {
  let count = 0
  let countCents = 0
  let adjustCents = 0
  let capCents = 0
  let payableCents = 0
  const unitPrices: string[] = []
  for (const s of statements ?? []) {
    count += Number(s.verifyCount ?? 0)
    countCents += toCents(s.countAmount)
    adjustCents += toCents(s.adjustAmount)
    capCents += toCents(s.capDeduction)
    payableCents += toCents(s.payableAmount)
    if (s.unitPrice && !unitPrices.includes(s.unitPrice)) unitPrices.push(s.unitPrice)
  }
  return {
    verifyCount: count,
    unitPrices,
    countAmount: centsToAmount(countCents),
    adjustAmount: centsToAmount(adjustCents),
    capDeduction: centsToAmount(capCents),
    payableAmount: centsToAmount(payableCents),
  }
}

/* ---------- 后台补录的时间窗口：[今天 − 30 天, 昨天] ---------- */

export interface DateRange {
  start: string
  end: string
}

/** 补录可选时间范围（YYYY-MM-DD HH:mm:ss）：不晚于昨天、不早于 30 天前 */
export function supplementTimeRange(today: Date = new Date()): DateRange {
  return { start: formatDateTimeFull(startOfDay(addDays(today, -30))), end: formatDateTimeFull(endOfDay(addDays(today, -1))) }
}

/** 实际核销时间是否落在窗口内（含边界） */
export function isSupplementTimeValid(value: string | Date, today: Date = new Date()): boolean {
  if (!value) return false
  const d = typeof value === 'string' ? new Date(value.replace(' ', 'T')) : value
  if (Number.isNaN(d.getTime())) return false
  const start = startOfDay(addDays(today, -30)).getTime()
  const end = endOfDay(addDays(today, -1)).getTime()
  return d.getTime() >= start && d.getTime() <= end
}

/** B8 筛选默认时间范围：昨天至今天 */
export function defaultRecordRange(today: Date = new Date()): DateRange {
  return { start: formatDateTimeFull(startOfDay(addDays(today, -1))), end: formatDateTimeFull(endOfDay(today)) }
}

/** 预览接口的结算单 id：表里没写 id，兼容 id / statementId */
export function statementIdOf(row: { id?: number | string | null; statementId?: number | string | null } | null | undefined): number | null {
  if (!row) return null
  const v = row.id ?? row.statementId
  if (v === undefined || v === null || v === '') return null
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

/** excludeDates：兼容 JSON 字符串与数组 */
export function parseExcludeDates(v: string | string[] | null | undefined): string[] {
  if (v === null || v === undefined || v === '') return []
  if (Array.isArray(v)) return v.filter((x) => typeof x === 'string' && x.trim() !== '')
  try {
    const parsed = JSON.parse(v) as unknown
    if (Array.isArray(parsed)) return parsed.filter((x): x is string => typeof x === 'string')
    return []
  } catch {
    // 逗号分隔的兜底
    return String(v)
      .split(/[,，]/)
      .map((x) => x.trim())
      .filter(Boolean)
  }
}

/** 是否为结算流程中「待财务确认核减」等 B1 待办月份 */
export function monthOf(d: Date = new Date()): string {
  return formatDate(d).slice(0, 7)
}
