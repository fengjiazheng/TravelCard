/** 团购单 / 兑换码状态文案与操作（文档 1.5 状态与枚举总表、4.3 G0a 的状态 × 操作表） */

export interface OrderAction {
  key: string
  label: string
  /** 跳转目标；没有的是动作（如下载对账单） */
  to?: string
  /** 与发放模式对应的主入口（高亮） */
  primary?: boolean
}

export function textOf(map: Record<number, string>, v: number | null | undefined): string {
  if (v === undefined || v === null) return '—'
  return map[v] ?? String(v)
}

/** 团购单状态：0 待提交 ｜ 1 待付款 ｜ 2 执行中 ｜ 3 已完成 ｜ 4 已取消 */
export function orderStatusText(v: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  return textOf({ 0: '待提交', 1: '待付款', 2: '执行中', 3: '已完成', 4: '已取消' }, v)
}

export function orderStatusTagClass(v: number | null | undefined): string {
  if (v === 2) return 'g'
  if (v === 3) return 'p'
  if (v === 4) return ''
  return 'a'
}

/** 付款状态：0 待付款 ｜ 1 已确认 */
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

/** 兑换码状态：0 未使用 ｜ 1 已使用 ｜ 2 已作废 */
export function redeemStatusText(v: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  return textOf({ 0: '未使用', 1: '已使用', 2: '已作废' }, v)
}

/** 渠道单位类型：1 工会 ｜ 2 企业 ｜ 3 学校 ｜ 4 社区 */
export function unitTypeText(v: number | null | undefined): string {
  return textOf({ 1: '工会', 2: '企业', 3: '学校', 4: '社区' }, v)
}

/**
 * 按状态推导可用操作（本地为准；后端 actions[] 若带 {key,label} 则用它的 label）。
 * 待提交 → 继续填写；待付款 → 查看收款信息 / 上传替换合同；执行中 → 名单导入 / 兑换码 / 进度与对账（按 deliverMode 高亮）；
 * 已完成 → 下载对账单；已取消 → 只读。
 */
export function orderActions(order: {
  id: number
  status: number
  deliverMode?: number
  actions?: Array<string | { key: string; label?: string }>
}): OrderAction[] {
  const labels: Record<string, string> = {}
  for (const a of order.actions ?? []) {
    if (typeof a === 'string') labels[a] = a
    else if (a && a.key) labels[a.key] = a.label || a.key
  }
  const base = `/orders/${order.id}`
  const mk = (key: string, fallback: string, to?: string, primary = false): OrderAction => ({ key, label: labels[key] ?? fallback, to, primary })
  switch (order.status) {
    case 0:
      return [mk('continue', '继续填写', `${base}/contract`, true)]
    case 1:
      return [mk('pay-info', '查看收款信息', `${base}/contract`, true), mk('contract', '上传 / 替换合同', `${base}/contract`)]
    case 2:
      return [
        mk('import', '名单导入', `${base}/import`, order.deliverMode === 2),
        mk('codes', '兑换码', `${base}/codes`, order.deliverMode === 1),
        mk('progress', '进度与对账', `${base}/progress`),
      ]
    case 3:
      return [mk('statement', '下载对账单')]
    default:
      return []
  }
}

/** 激活率：后端给小数（0.643）或百分数（64.3）都显示成「64.3%」 */
export function formatRate(v: number | string | null | undefined, digits = 1): string {
  if (v === null || v === undefined || v === '') return '—'
  const n = typeof v === 'number' ? v : Number(v)
  if (!Number.isFinite(n)) return '—'
  const pct = Math.abs(n) <= 1 ? n * 100 : n
  return `${pct.toFixed(digits)}%`
}

/** 激活率进度条 0~100 */
export function ratePercent(v: number | string | null | undefined): number {
  if (v === null || v === undefined || v === '') return 0
  const n = typeof v === 'number' ? v : Number(v)
  if (!Number.isFinite(n)) return 0
  const pct = Math.abs(n) <= 1 ? n * 100 : n
  return Math.max(0, Math.min(100, Math.round(pct * 10) / 10))
}
