/**
 * 核销端状态文案与错误码指引（纯函数，便于单测）。
 * 状态名以文档 1.5 为准；核销失败提示语与下一步以文档 4.5.7 / 5.5.6 为准。
 */
import { ApiError, NET_ERROR, TIMEOUT_ERROR } from '../api/http'

/** 客服电话：等用户给真实号码后填进来；为空时提示里不出现电话 */
export const SERVICE_PHONE = ''

/** 卡状态 t_card.status */
export const CARD_STATUS_TEXT: Record<number, string> = {
  0: '待实名',
  1: '有效',
  2: '已过期',
  3: '已冻结',
  4: '已退款',
  5: '审核中',
  6: '已作废',
}

/** status=5 且 verifyStatus=2 时展示「审核不通过」 */
export function cardStatusText(status: number | null | undefined, verifyStatus?: number | null): string {
  if (status === 5 && verifyStatus === 2) return '审核不通过'
  if (status === undefined || status === null) return '—'
  return CARD_STATUS_TEXT[status] ?? String(status)
}

/** 卡状态的标签颜色 */
export function cardStatusTagClass(status: number | null | undefined, verifyStatus?: number | null): string {
  if (status === 1) return 'g'
  if (status === 5 && verifyStatus === 2) return 'r'
  if (status === 3 || status === 4 || status === 6) return 'r'
  if (status === 2) return 'a'
  if (status === 0 || status === 5) return 'a'
  return ''
}

/** 核销方式 verify_type：1 扫码 ｜ 2 手输卡号 ｜ 3 后台补录 */
export function verifyTypeText(type: number | null | undefined): string {
  if (type === 1) return '扫码'
  if (type === 2) return '手输卡号'
  if (type === 3) return '后台补录'
  return type === undefined || type === null ? '—' : String(type)
}

/** 核销记录状态：1 有效 ｜ 2 已撤销 */
export function recordStatusText(status: number | null | undefined): string {
  if (status === 1) return '有效'
  if (status === 2) return '已撤销'
  return status === undefined || status === null ? '—' : String(status)
}

/** 结算单状态：0 草稿 ｜ 1 待确认 ｜ 2 已确认 ｜ 3 已付款 ｜ 4 有异议 */
export function statementStatusText(status: number | null | undefined, statusName?: string | null): string {
  if (statusName) return statusName
  if (status === 0) return '草稿'
  if (status === 1) return '待确认'
  if (status === 2) return '已确认'
  if (status === 3) return '已付款'
  if (status === 4) return '有异议'
  return status === undefined || status === null ? '—' : String(status)
}

export function statementStatusTagClass(status: number | null | undefined): string {
  if (status === 1) return 'a'
  if (status === 2) return 'g'
  if (status === 3) return 'p'
  if (status === 4) return 'r'
  return ''
}

/** 结算明细类型：1 核销明细 ｜ 2 红字冲减 ｜ 3 封顶核减 */
export function itemTypeText(type: number | null | undefined): string {
  if (type === 1) return '核销明细'
  if (type === 2) return '红字冲减'
  if (type === 3) return '封顶核减'
  return type === undefined || type === null ? '—' : String(type)
}

/** 核销端角色：1 检票员 ｜ 2 景区管理员 */
export function verifyRoleText(role: number | null | undefined): string {
  if (role === 2) return '景区管理员'
  if (role === 1) return '检票员'
  return role === undefined || role === null ? '—' : String(role)
}

/** 常见复姓（用于姓氏头像）；其余取第一个字 */
const COMPOUND_SURNAMES = [
  '欧阳', '上官', '司马', '诸葛', '司徒', '东方', '独孤', '南宫', '万俟', '闻人', '夏侯', '令狐', '尉迟', '公羊',
  '澹台', '公冶', '宗政', '濮阳', '淳于', '单于', '太叔', '申屠', '公孙', '仲孙', '轩辕', '钟离', '宇文', '长孙',
  '慕容', '鲜于', '闾丘', '司空', '皇甫', '第五', '乐正', '拓跋', '西门', '东门', '南门', '呼延', '端木', '百里',
]

/** 从脱敏姓名取姓氏：张* / 张 * → 张；欧阳* → 欧阳。取不到返回空串。 */
export function surnameOf(maskedName: string | null | undefined): string {
  if (!maskedName) return ''
  const name = String(maskedName).replace(/[\s*＊·]/g, '')
  if (!name) return ''
  const two = name.slice(0, 2)
  if (name.length >= 2 && COMPOUND_SURNAMES.includes(two)) return two
  return name.slice(0, 1)
}

/** 年度剩余次数：null → 不限；数字 → 剩余 N 次 */
export function remainText(remain: number | null | undefined): string {
  if (remain === null || remain === undefined) return '不限'
  return `剩余 ${remain} 次`
}

/** 容错取持卡人脱敏姓名：表里叫 holderMask，7.3 示例里叫 holderName */
export function holderText(row: { holderMask?: string | null; holderName?: string | null } | null | undefined): string {
  if (!row) return ''
  return row.holderMask || row.holderName || ''
}

/**
 * 容错取权益文案：字符串直接用；对象拼成「免首道门票，每日 1 次」。
 * 后端 text 里可能已经带「 · 每日 1 次」（中点串）：中点换成逗号，已经写了次数就不再追加。
 */
export function benefitText(card: { benefit?: { text?: string; limitPerDay?: number | null } | string | null } | null | undefined): string {
  if (!card || !card.benefit) return ''
  const b = card.benefit
  if (typeof b === 'string') return plainBenefit(b)
  const text = plainBenefit(b.text ?? '')
  const limit = typeof b.limitPerDay === 'number' && b.limitPerDay > 0 && !/次/.test(text) ? `，每日 ${b.limitPerDay} 次` : ''
  return `${text}${limit}`
}

/** 中点串改成逗号：「免首道门票 · 每日 1 次」→「免首道门票，每日 1 次」 */
function plainBenefit(text: string): string {
  return text.trim().replace(/\s*[·•]\s*/g, '，')
}

export const BUSY_MESSAGE = '系统繁忙，请稍后重试'
export const NETWORK_TITLE = '网络异常'
export const NETWORK_MESSAGE = '网络异常，请记录卡号后 4 位与时间，稍后由运营补录'

/** 找谁：有客服电话就给电话，没有就让找运营 */
function contactText(): string {
  return SERVICE_PHONE ? `客服电话 ${SERVICE_PHONE}` : '请联系运营'
}

export interface FailGuide {
  /** 给检票员看的原因（一行） */
  text: string
  /** 给检票员的下一步（一行） */
  guide: string
}

/** 文档 4.5.7：错误码 → 原因 + 下一步 */
export const VERIFY_FAIL_GUIDE: Record<number, FailGuide> = {
  3006: { text: '码已过期，请让游客刷新后重试', guide: '让游客退出动态码页重新进入，再扫一次；还是不行改用手输卡号' },
  3005: { text: '码无效，请让游客刷新后重试', guide: '确认扫的是游客本人的动态码；还是不行改用手输卡号' },
  3001: { text: '卡号有误，请核对', guide: '让游客打开「卡包」核对卡号' },
  3003: { text: '该卡已过有效期', guide: '可让游客在小程序里续费，续费后即可入园' },
  3007: { text: '今日已在本景区核销过', guide: '同卡同景区每天只能核销 1 次，请勿重复放行；有异议到「当日记录」核对' },
  3008: { text: '该卡本年次数已用完', guide: '按权益约定处理，必要时联系运营' },
  3009: { text: '该卡不含本景区权益', guide: '让游客在「景区」页确认权益范围' },
  3010: { text: '该卡在法定节假日不可用', guide: '按景区与运营的约定处理' },
  3002: { text: '该卡已冻结，请联系客服', guide: contactText() },
  3004: { text: '请先完成实名认证', guide: '让游客在小程序里完成实名认证后再来' },
  3011: { text: '学生证审核中', guide: '让游客等审核通过后再来，一般 1~2 个工作日' },
  4003: { text: '学生证审核未通过', guide: '让游客到订单页选补差价或退款' },
  3012: { text: '该卡已失效', guide: '兑换码卡超期找工会经办人，其余联系运营' },
  3013: { text: '该卡已退款', guide: '兑换码卡超期找工会经办人，其余联系运营' },
  3014: { text: '该卡已暂停使用', guide: '兑换码卡超期找工会经办人，其余联系运营' },
  2002: { text: '账号已停用，请联系运营', guide: '重新登录试试；还是不行找运营' },
  2004: { text: '请先修改初始密码', guide: '按提示设置新密码后重新登录' },
}

/** 网络超时的指引（不是核销失败） */
export const NETWORK_GUIDE: FailGuide = {
  text: NETWORK_MESSAGE,
  guide: '按纸质登记表登记后放行，不要重复操作，次日由运营补录',
}

/** 错误码 → 指引；未知错误码给通用指引 */
export function verifyFailGuide(code: number | null | undefined): FailGuide {
  if (code === TIMEOUT_ERROR || code === NET_ERROR) return NETWORK_GUIDE
  if (code !== null && code !== undefined && VERIFY_FAIL_GUIDE[code]) return VERIFY_FAIL_GUIDE[code]
  return { text: '核销未完成', guide: '核对卡号后重试；还是不行请联系运营' }
}

/** 错误码 → 情形短名（V4b / V6 对照表的「原因」列） */
export const VERIFY_FAIL_CAUSES: Record<number, string> = {
  3006: '动态码过期',
  3005: '动态码无效',
  3001: '卡号有误',
  3003: '卡已过期',
  3007: '今日已核销',
  3008: '年次数用尽',
  3002: '卡被冻结',
  3009: '非本景区权益',
  3010: '节假日不可用',
  2002: '账号已停用',
  2004: '未改初始密码',
  3004: '卡未实名',
  3011: '学生证审核中',
  4003: '学生证审核未通过',
  3012: '已作废',
  3013: '已退款',
  3014: '已暂停使用',
}

export interface CauseRow extends FailGuide {
  code: number
  cause: string
}

/** V4b「其他常见原因」对照表（静态，排除当前错误码） */
export function otherCommonCauses(currentCode: number | null | undefined, limit = 4): CauseRow[] {
  return failCauseRows().filter((c) => c.code !== currentCode).slice(0, limit)
}

/** V6 统计页的完整对照表（4.5.7 全表，按文档顺序） */
export function failCauseRows(): CauseRow[] {
  return [3006, 3005, 3001, 3003, 3007, 3008, 3009, 3010, 3002, 3004, 3011, 4003, 3012, 3013, 3014, 2002, 2004].map(
    (code) => ({ code, cause: VERIFY_FAIL_CAUSES[code] ?? '其他', ...VERIFY_FAIL_GUIDE[code] }),
  )
}

/** ApiError 的错误码；其它异常返回 undefined */
export function apiErrorCode(err: unknown): number | undefined {
  return err instanceof ApiError ? err.code : undefined
}

/** 可展示的错误文案：ApiError 用 msg，9001 用统一文案 */
export function apiErrorMessage(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.code === 9001) return BUSY_MESSAGE
    return err.message || '请求失败'
  }
  if (err instanceof Error && err.message) return err.message
  return BUSY_MESSAGE
}

export function isNetworkError(err: unknown): boolean {
  const code = apiErrorCode(err)
  return isNetworkCode(code)
}

/** -1 网络异常 / -2 超时 */
export function isNetworkCode(code: number | null | undefined): boolean {
  return code === TIMEOUT_ERROR || code === NET_ERROR
}

export type ApiOutcome =
  | { kind: 'network' }
  | { kind: 'mustChangePwd' }
  | { kind: 'unauthorized' }
  | { kind: 'busy'; msg: string }
  | { kind: 'stay'; msg: string }
  | { kind: 'forbidden'; msg: string }
  | { kind: 'fail'; code: number; msg: string }

/**
 * 把查卡 / 核销接口的异常归类：
 * - 超时 / 网络错误 → network（弹「网络异常」，绝不显示为核销失败）
 * - 2004 → 改密页；2001 → 登录页；9001 → 系统繁忙
 * - 3001 且在手输页 → 留在本页提示
 * - 2002 → 无权限 / 账号停用（核销流程进失败页；结算页提示并返回）
 * - 其余业务码 → 失败页（带 code + msg）
 */
export function classifyApiError(err: unknown, opts: { cardNotFoundStays?: boolean } = {}): ApiOutcome {
  const code = apiErrorCode(err)
  const msg = apiErrorMessage(err)
  if (code === TIMEOUT_ERROR || code === NET_ERROR) return { kind: 'network' }
  if (code === 2001) return { kind: 'unauthorized' }
  if (code === 2004) return { kind: 'mustChangePwd' }
  if (code === 9001) return { kind: 'busy', msg: BUSY_MESSAGE }
  if (code === 2002) return { kind: 'forbidden', msg }
  if (code === 3001 && opts.cardNotFoundStays) return { kind: 'stay', msg: msg || '卡号有误，请核对' }
  if (code === undefined) return { kind: 'busy', msg: BUSY_MESSAGE }
  return { kind: 'fail', code, msg }
}

/** YYYY-MM-DD（本地时区） */
export function todayStr(d: Date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/** '2026-11-26 09:12:33' → '09:12'；格式不对返回原值 */
export function formatTimeOnly(value: string | null | undefined): string {
  if (!value) return ''
  const m = value.match(/^\d{4}-\d{2}-\d{2}[ T](\d{2}:\d{2})/)
  return m ? m[1] : value
}

/** 结算明细里可用于提异议的核销记录 ID（#33 没写明字段名：优先 recordId，其次 id；红字冲减 / 封顶核减行没有记录 ID） */
export function itemRecordId(item: { recordId?: number; id?: number; itemType?: number } | null | undefined): number | null {
  if (!item) return null
  if (item.itemType !== undefined && item.itemType !== 1) return null
  const id = item.recordId ?? item.id
  return typeof id === 'number' && Number.isFinite(id) ? id : null
}

/** 明细行「计入结算」：核销明细为是；红字冲减（被标记不计费的记录）为否；封顶核减行不是记录 → — */
export function itemIncludedText(item: { itemType?: number; settleExclude?: number } | null | undefined): string {
  if (!item) return '—'
  if (item.settleExclude === 1) return '否'
  if (item.itemType === 1) return '是'
  if (item.itemType === 2) return '否'
  if (item.itemType === 3) return '—'
  return '是'
}

/** 提异议原因：5~200 字 */
export function isValidObjectionReason(reason: string): boolean {
  const len = reason.trim().length
  return len >= 5 && len <= 200
}

/** 今天的 YYYY-MM-DD HH:mm:ss（接口时间格式） */
export function nowDateTime(d: Date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${todayStr(d)} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
