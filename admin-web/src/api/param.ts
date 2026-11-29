import { get, post, type PageResult } from './http'

/** #93~#94 全局参数（仅超管可改） */

export interface SysParam {
  paramKey: string
  paramName: string
  paramValue: string
  valueType?: string
  minValue?: string | number | null
  maxValue?: string | number | null
  description?: string
  updateByName?: string | null
  updateTime?: string | null
}

export function fetchParams(): Promise<SysParam[]> {
  return get<SysParam[]>('/admin/params')
}

/** #94：value、superPassword 必填；2002（非超管或二次确认失败）、1001（超出取值范围） */
export function updateParam(key: string, body: { value: string; superPassword: string }): Promise<unknown> {
  return post<unknown>(`/admin/params/${encodeURIComponent(key)}`, body)
}
