/**
 * 交易 / 卡 / 实名 / 账号侧的状态文案与选项（文档 1.5 状态与枚举总表、3.7 权限点清单）。
 */
import type { AdminRole } from './roles'

export type TagType = 'success' | 'warning' | 'danger' | 'info' | 'primary'

/** 卡状态 t_card.status；status=5 且 verifyStatus=2 展示「审核不通过」 */
export function cardStatusText(status: number | null | undefined, verifyStatus?: number | null, statusName?: string | null): string {
  if (statusName) return statusName
  if (status === 5 && verifyStatus === 2) return '审核不通过'
  switch (status) {
    case 0:
      return '待实名'
    case 1:
      return '有效'
    case 2:
      return '已过期'
    case 3:
      return '已冻结'
    case 4:
      return '已退款'
    case 5:
      return '审核中'
    case 6:
      return '已作废'
    default:
      return status === undefined || status === null ? '—' : String(status)
  }
}

export function cardStatusTagType(status: number | null | undefined, verifyStatus?: number | null): TagType {
  if (status === 1) return 'success'
  if (status === 5 && verifyStatus === 2) return 'danger'
  if (status === 3 || status === 4 || status === 6) return 'danger'
  if (status === 0 || status === 2 || status === 5) return 'warning'
  return 'info'
}

/** 卡来源 source_type */
export function sourceTypeText(v: number | null | undefined): string {
  return v === 1 ? '个人自购' : v === 2 ? '兑换码' : v === 3 ? '批量开卡' : v === undefined || v === null ? '—' : String(v)
}

/** 订单扩展业务类型 biz_type */
export function bizTypeText(v: number | null | undefined): string {
  return v === 1 ? '购卡' : v === 2 ? '续费' : v === 3 ? '补差价' : v === undefined || v === null ? '—' : String(v)
}

/** 退款类型 refund_type */
export function refundTypeText(v: number | null | undefined): string {
  switch (v) {
    case 0:
      return '无'
    case 1:
      return '系统自动·未实名超期'
    case 2:
      return '系统自动·学生证驳回后 7 天未选'
    case 3:
      return '用户选择·学生证驳回后选退款'
    case 4:
      return '客服受理的例外'
    default:
      return v === undefined || v === null ? '—' : String(v)
  }
}

/** 退款状态 refund_status：0 无 ｜ 1 客服受理中 ｜ 2 待财务审核 ｜ 3 待打款 ｜ 4 已退款 ｜ 5 已驳回 */
export function refundStatusText(v: number | null | undefined): string {
  switch (v) {
    case 0:
      return '无'
    case 1:
      return '客服受理中'
    case 2:
      return '待财务审核'
    case 3:
      return '待打款'
    case 4:
      return '已退款'
    case 5:
      return '已驳回'
    default:
      return v === undefined || v === null ? '—' : String(v)
  }
}

export function refundStatusTagType(v: number | null | undefined): TagType {
  if (v === 4) return 'success'
  if (v === 5) return 'info'
  if (v === 3) return 'primary'
  return 'warning'
}

/** 学生证核验 verify_status：0 待审 ｜ 1 通过 ｜ 2 驳回 */
export function verifyStatusText(v: number | null | undefined): string {
  return v === 0 ? '待审' : v === 1 ? '通过' : v === 2 ? '驳回' : v === undefined || v === null ? '—' : String(v)
}

/** 销售渠道 channel_type：1 工会 ｜ 2 市民 ｜ 3 学生 */
export function channelTypeText(v: number | null | undefined, name?: string | null): string {
  if (name) return name
  return v === 1 ? '工会' : v === 2 ? '市民' : v === 3 ? '学生' : v === undefined || v === null ? '—' : String(v)
}

export function channelTypeTagType(v: number | null | undefined): TagType {
  return v === 1 ? 'primary' : v === 3 ? 'warning' : 'success'
}

/** 支付方式：文档未定义枚举，按常见值容错 */
export function payTypeText(v: string | number | null | undefined, name?: string | null): string {
  if (name) return name
  if (v === undefined || v === null || v === '') return '—'
  const key = String(v).toLowerCase()
  const map: Record<string, string> = { wechat: '微信支付', wx: '微信支付', wxpay: '微信支付', micro: '微信支付', offline: '对公转账', transfer: '对公转账', corp: '对公转账', redeem: '兑换码', free: '无需支付' }
  return map[key] ?? String(v)
}

/** 后台角色 */
export function roleText(role: string | null | undefined): string {
  if (role === 'SUPER_ADMIN') return '超级管理员'
  if (role === 'OPERATOR') return '运营专员'
  if (role === 'FINANCE') return '财务'
  return role ? String(role) : '—'
}

/**
 * 核销率等比率：后端给小数（0.602）或百分数（60.2）都显示成「60.2%」。
 * 规则：|v| ≤ 1 按小数处理（1 → 100%），> 1 按百分数处理。
 */
export function formatRate(v: number | string | null | undefined, digits = 1): string {
  if (v === null || v === undefined || v === '') return '—'
  const n = typeof v === 'number' ? v : Number(v)
  if (!Number.isFinite(n)) return '—'
  const pct = Math.abs(n) <= 1 ? n * 100 : n
  return `${pct.toFixed(digits)}%`
}

/** 数量：千分位；空值 → — */
export function formatCount(v: number | string | null | undefined): string {
  if (v === null || v === undefined || v === '') return '—'
  const n = typeof v === 'number' ? v : Number(v)
  if (!Number.isFinite(n)) return '—'
  return n.toLocaleString('zh-CN', { maximumFractionDigits: 0 })
}

export interface Option<T = number> {
  value: T
  label: string
}

export const CHANNEL_TYPE_OPTIONS: Option[] = [
  { value: 1, label: '工会' },
  { value: 2, label: '市民' },
  { value: 3, label: '学生' },
]

export const CARD_STATUS_OPTIONS: Option[] = [
  { value: 0, label: '待实名' },
  { value: 1, label: '有效' },
  { value: 2, label: '已过期' },
  { value: 3, label: '已冻结' },
  { value: 4, label: '已退款' },
  { value: 5, label: '审核中' },
  { value: 6, label: '已作废' },
]

export const REFUND_STATUS_OPTIONS: Option[] = [
  { value: 1, label: '客服受理中' },
  { value: 2, label: '待财务审核' },
  { value: 3, label: '待打款' },
  { value: 4, label: '已退款' },
  { value: 5, label: '已驳回' },
]

export const ADMIN_ROLE_OPTIONS: Option<string>[] = [
  { value: 'OPERATOR', label: '运营专员' },
  { value: 'FINANCE', label: '财务' },
  { value: 'SUPER_ADMIN', label: '超级管理员' },
]

/** 冻结 / 解冻原因 */
export const FREEZE_REASON_OPTIONS = ['风险', '投诉', '退款处理中', '其他']
/** 补发原因 */
export const REISSUE_REASON_OPTIONS = ['手机丢失', '卡异常', '其他']
/** 学生证驳回原因 */
export const STUDENT_REJECT_REASONS = ['模糊不清', '信息不全', '非本人', '已过期', '其他']

/** 学生证持卡人类型（holderType）：文档未定义，按 1 学生 容错 */
export function holderTypeText(v: number | null | undefined): string {
  return v === 1 ? '学生' : v === undefined || v === null ? '—' : String(v)
}

export type RefundAction = 'accept' | 'reject' | 'approve'

/**
 * 退款审核可用操作（文档 5.8.2 / B3）：
 * - 1 客服受理中：运营 / 超管可「受理通过」，所有后台角色可「驳回」
 * - 2 待财务审核：财务 / 超管可「审核并发起退款」，所有后台角色可「驳回」
 */
export function refundActions(refundStatus: number | null | undefined, role: AdminRole | null): RefundAction[] {
  if (refundStatus === 1) {
    const actions: RefundAction[] = ['reject']
    if (role === 'OPERATOR' || role === 'SUPER_ADMIN') actions.unshift('accept')
    return actions
  }
  if (refundStatus === 2) {
    const actions: RefundAction[] = ['reject']
    if (role === 'FINANCE' || role === 'SUPER_ADMIN') actions.unshift('approve')
    return actions
  }
  return []
}

export const REFUND_ACTION_LABELS: Record<RefundAction, string> = {
  accept: '受理通过',
  approve: '审核并发起退款',
  reject: '驳回',
}

/** 3.7 权限点清单（后台三个角色的只读矩阵） */
export interface RoleMatrixRow {
  point: string
  operator: boolean
  finance: boolean
  super: boolean
}

export const ROLE_MATRIX: RoleMatrixRow[] = [
  { point: '卡产品 / 价格规则', operator: true, finance: false, super: true },
  { point: '订单查询 / 线下收款登记 / 手工开卡', operator: true, finance: false, super: true },
  { point: '退款受理（客服）', operator: true, finance: false, super: true },
  { point: '退款审核与打款', operator: false, finance: true, super: true },
  { point: '学生证审核', operator: true, finance: false, super: true },
  { point: '卡查询 / 冻结 / 延期 / 补发 / 换绑', operator: true, finance: false, super: true },
  { point: '商户与权益配置', operator: true, finance: false, super: true },
  { point: '核销员账号管理', operator: true, finance: false, super: true },
  { point: '核销记录查询 / 后台补录', operator: true, finance: false, super: true },
  { point: '结算出单', operator: true, finance: true, super: true },
  { point: '逐笔复核 / 红字冲减重出单', operator: true, finance: false, super: true },
  { point: '封顶核减确认', operator: false, finance: true, super: true },
  { point: '付款登记', operator: false, finance: true, super: true },
  { point: '工会建档 / 代下单 / 批量开卡 / 生成兑换码', operator: true, finance: false, super: true },
  { point: '查看审计日志', operator: true, finance: true, super: true },
  { point: '修改全局参数', operator: false, finance: false, super: true },
  { point: '后台账号与角色', operator: false, finance: false, super: true },
]

/** 后台工作台待办 key → 路由与筛选（B1 的路由 query 契约） */
export interface TodoLink {
  path: string
  query: Record<string, string>
}

export const TODO_LINKS: Record<string, TodoLink> = {
  studentVerify: { path: '/holders/verify', query: { verifyStatus: '0' } },
  abnormalHolder: { path: '/holders/verify', query: { tab: 'abnormal' } },
  paidUnopened: { path: '/orders', query: { tab: 'paidUnopened' } },
  statementCap: { path: '/settle', query: { status: '0' } },
  statementObjection: { path: '/settle', query: { status: '4' } },
}

/** 待办 key 的中文（后端未给 label 时兜底） */
export const TODO_LABELS: Record<string, string> = {
  studentVerify: '待审学生证',
  abnormalHolder: '异常实名待处理',
  paidUnopened: '已支付未开卡',
  statementCap: '待财务确认核减的结算单',
  statementObjection: '有异议待复核',
}

/** 按待办 key 解析跳转目标；结算单类待办带当前月份 */
export function todoLinkOf(key: string | undefined | null, month: string): TodoLink | null {
  if (!key) return null
  const link = TODO_LINKS[key]
  if (!link) return null
  if (key === 'statementCap' || key === 'statementObjection') return { path: link.path, query: { ...link.query, month } }
  return link
}

/* ---------- 换绑（B4）的前端格式校验（文档 5.4.1） ---------- */

/** 身份证 18 位（末位可为 X）+ ISO 7064 MOD 11-2 校验位 */
export function isValidIdCard(id: string): boolean {
  const s = id.trim().toUpperCase()
  if (!/^\d{17}[\dX]$/.test(s)) return false
  const w = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
  const codes = '10X98765432'
  let sum = 0
  for (let i = 0; i < 17; i++) sum += Number(s[i]) * w[i]
  return codes[sum % 11] === s[17]
}

/** 手机号 11 位、1 开头 */
export function isValidMobile(m: string): boolean {
  return /^1\d{10}$/.test(m.trim())
}

/** 姓名 2~20 个字符；允许汉字、字母、空格与「·」 */
export function isValidPersonName(name: string): boolean {
  const n = name.trim()
  return n.length >= 2 && n.length <= 20 && /^[一-龥A-Za-z·\s]+$/.test(n)
}
