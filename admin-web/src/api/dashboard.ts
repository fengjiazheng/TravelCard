import { get } from './http'
import type { PageResult } from './http'

/** #50 GET /admin/dashboard：工作台（O/F/S），month 默认当月 */

export interface DashboardKpi {
  soldCards?: number
  /** 核销率：后端可能给小数（0.602）或百分数（60.2） */
  verifyRate?: number | string
  monthVerify?: number
  /** 待出结算单（家） */
  pendingStatements?: number
}

export interface ChannelProgress {
  channelType?: number
  channelName?: string
  target?: number
  actual?: number
}

export interface DashboardTodo {
  key?: string
  label?: string
  count?: number
  path?: string
  query?: Record<string, string>
}

export interface MerchantRank {
  merchantId?: number
  merchantName?: string
  verifyCount?: number
  unitPrice?: string
  countAmount?: string
  adjustAmount?: string
  capDeduction?: string
  payableAmount?: string
  tier?: string
}

export interface DashboardData {
  kpi?: DashboardKpi
  channelProgress?: ChannelProgress[]
  todos?: DashboardTodo[]
  merchantRank?: MerchantRank[]
}

export function fetchDashboard(month?: string): Promise<DashboardData> {
  return get<DashboardData>('/admin/dashboard', month ? { month } : undefined)
}
