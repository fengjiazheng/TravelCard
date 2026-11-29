import { get, type PageResult } from './http'

/** #95 审计日志（O/F/S）：只读，不可编辑、不可删除 */

export interface AuditLog {
  id: number
  operatorId?: number
  operatorName?: string
  action?: string
  actionName?: string
  targetType?: string
  targetId?: string | number | null
  summary?: string
  ip?: string
  createTime: string
  /** 变更前后 JSON（脱敏）；列表可能不带，详情接口另行提供 */
  before?: Record<string, unknown> | string | null
  after?: Record<string, unknown> | string | null
}

export interface AuditLogQuery {
  pageNo: number
  pageSize: number
  startTime?: string
  endTime?: string
  operatorId?: number | ''
  action?: string
  targetType?: string
  targetId?: string
}

export function fetchAuditLogs(params: AuditLogQuery): Promise<PageResult<AuditLog>> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  for (const k of ['startTime', 'endTime', 'operatorId', 'action', 'targetType', 'targetId'] as const) {
    const v = params[k]
    if (v !== '' && v !== undefined && v !== null) q[k] = v
  }
  return get<PageResult<AuditLog>>('/admin/audit-logs', q)
}
