import { get, post, type PageResult } from './http'

/** #64~#65 卡管理（O/S）；「查看完整卡号」本期不提供，列表只显示后 4 位 */

export interface CardQuery {
  pageNo: number
  pageSize: number
  cardNo?: string
  mobileTail?: string
  idCardTail?: string
  channelType?: number | ''
  status?: number | ''
  startDateFrom?: string
  startDateTo?: string
}

export interface CardRow {
  cardId: number
  cardNoTail: string
  cardNoMask?: string
  channelType?: number
  holderMask?: string
  idCardTail?: string
  mobileMask?: string
  status?: number
  statusName?: string
  verifyStatus?: number
  startDate?: string
  expireDate?: string
  verifyCount?: number
  sourceType?: number
  /** 乐观锁版本：#64 的列表字段里没有，后端补充返回；缺失时传 0 */
  version?: number
}

export interface CardKpi {
  active?: number
  pendingRealname?: number
  frozen?: number
  refunded?: number
}

export interface CardPage extends PageResult<CardRow> {
  kpi?: CardKpi
}

export type CardAction = 'freeze' | 'unfreeze' | 'extend' | 'reissue' | 'rebind'

export interface NewHolder {
  realName: string
  idCardNo: string
  mobile: string
}

export interface CardActionBody {
  action: CardAction
  days?: number
  reason: string
  newHolder?: NewHolder
  version: number
}

export function fetchCards(params: CardQuery): Promise<CardPage> {
  const q: Record<string, unknown> = { pageNo: params.pageNo, pageSize: params.pageSize }
  for (const k of ['cardNo', 'mobileTail', 'idCardTail', 'channelType', 'status', 'startDateFrom', 'startDateTo'] as const) {
    const v = params[k]
    if (v !== undefined && v !== null && v !== '') q[k] = v
  }
  return get<CardPage>('/admin/cards', q)
}

/** #65：ok、newStatus；4001（换绑超限）、1001（状态不允许 / 版本冲突） */
export function cardAction(cardId: number, body: CardActionBody): Promise<{ ok?: boolean; newStatus?: number }> {
  return post<{ ok?: boolean; newStatus?: number }>(`/admin/cards/${cardId}/action`, body)
}
