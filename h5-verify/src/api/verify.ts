import { get, post } from './http'

/**
 * 核销端接口（文档 7.2.2 #25~#30）。
 * 查卡 / 核销请求超时 3 秒：超时被 http.ts 映射成 ApiError(-2)，页面按「网络异常」处理，不显示为核销失败。
 */

export const VERIFY_TIMEOUT = 3000

/** #25 的 benefit：表里是对象 {text, limitPerDay}，7.3.2 示例里是字符串——两种都兼容 */
export interface BenefitInfo {
  text?: string
  limitPerDay?: number | null
}

/** #25 / #26 查卡返回（字段名以 7.2.2 的表为准，兼容 7.3.2 示例里的 holderName / statusName） */
export interface VerifyCard {
  holderMask?: string
  holderName?: string
  cardNoTail?: string
  status?: number
  statusName?: string
  expireDate?: string
  benefit?: BenefitInfo | string | null
  verifiedToday?: boolean
  lastVerifyTime?: string | null
  /** null 表示本年不限次 */
  remainThisYear?: number | null
}

/** #27 POST /verify 的返回（不含任何金额） */
export interface VerifyResultData {
  recordId: number
  holderMask?: string
  holderName?: string
  cardNoTail?: string
  merchantName?: string
  verifyTime?: string
  /** 该卡累计核销次数 */
  verifyCount?: number
}

export interface SubmitVerifyParams {
  cardNo: string
  /** verifyType=1 时必填 */
  dynamicCode?: string | null
  /** 1 扫码 ｜ 2 手输 */
  verifyType: 1 | 2
  /** 幂等键（UUID） */
  requestId: string
}

/** #29 记录行 */
export interface VerifyRecord {
  recordId: number
  verifyTime: string
  holderMask?: string
  holderName?: string
  cardNoTail?: string
  /** 1 扫码 ｜ 2 手输卡号 ｜ 3 后台补录 */
  verifyType?: number
  /** 1 有效 ｜ 2 已撤销 */
  status?: number
  canCancel?: boolean
  operatorName?: string
}

/** #30 */
export interface VerifyStats {
  todayCount?: number
  todayCancelled?: number
  monthCount?: number
}

/** 撤销原因（#28 的接口值）：误扫 / 未入园 / 设备故障 */
export type CancelReason = '误扫' | '未入园' | '设备故障'

export const CANCEL_REASONS: Array<{ value: CancelReason; label: string }> = [
  { value: '误扫', label: '误扫（扫错 / 重复扫）' },
  { value: '未入园', label: '游客未入园' },
  { value: '设备故障', label: '设备故障' },
]

/** #25 GET /verify/card（扫码，校验动态码） */
export function fetchCardByCode(cardNo: string, dynamicCode: string): Promise<VerifyCard> {
  return get<VerifyCard>('/verify/card', { cardNo, dynamicCode }, { timeout: VERIFY_TIMEOUT })
}

/** #26 GET /verify/card/by-no（手输，不校验动态码） */
export function fetchCardByNo(cardNo: string): Promise<VerifyCard> {
  return get<VerifyCard>('/verify/card/by-no', { cardNo }, { timeout: VERIFY_TIMEOUT })
}

/** #27 POST /verify：成功返回 recordId 等；3005~3014 / 2002 / 2004 为业务失败 */
export function submitVerify(params: SubmitVerifyParams): Promise<VerifyResultData> {
  return post<VerifyResultData>('/verify', params, { timeout: VERIFY_TIMEOUT })
}

/** #28 POST /verify/{id}/cancel：1001（超过 10 分钟或非本人记录） */
export function cancelRecord(
  id: number,
  params: { reason: CancelReason; remark?: string; requestId: string },
): Promise<unknown> {
  return post<unknown>(`/verify/${id}/cancel`, params)
}

/** #29 GET /verify/records：date 默认今天；all=true 景区管理员看本景区全部 */
export function fetchRecords(params: { date?: string; all?: boolean } = {}): Promise<VerifyRecord[]> {
  const query: Record<string, unknown> = {}
  if (params.date) query.date = params.date
  if (params.all) query.all = true
  return get<VerifyRecord[]>('/verify/records', query)
}

/** #30 GET /verify/stats */
export function fetchStats(): Promise<VerifyStats> {
  return get<VerifyStats>('/verify/stats')
}
