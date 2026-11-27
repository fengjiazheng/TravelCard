import axios, { type AxiosRequestConfig } from 'axios'

/**
 * HTTP 客户端：对接后端统一返回结构 {code,msg,data,traceId}。
 * - 请求：自动带 Authorization: Bearer <token>
 * - 响应：code=0 直接返回 data；非 0 抛 ApiError；2001 触发登出
 * - 超时：默认 8 秒；名单导入等大文件请求在 api 层单独放宽
 *
 * API 契约见 docs/DEV-DOC-V2.0.html 第七章（接口清单与字段）。
 */
export const API_BASE: string = (import.meta.env.VITE_API_BASE as string | undefined) ?? '/api/v1'

export const TOKEN_KEY = 'yq.admin.token'

export interface ApiEnvelope<T> {
  code: number
  msg: string
  data: T
  traceId?: string
}

export class ApiError extends Error {
  code: number
  traceId?: string
  constructor(code: number, msg: string, traceId?: string) {
    super(msg)
    this.name = 'ApiError'
    this.code = code
    this.traceId = traceId
  }
}

/** 网络层错误统一映射成 ApiError：code=-1 网络异常、-2 超时、404 接口不存在 */
export const NET_ERROR = -1
export const TIMEOUT_ERROR = -2

/** 把统一返回结构拆成 data 或 ApiError（纯函数，便于单测）。 */
export function unwrapEnvelope<T>(body: ApiEnvelope<T>): T {
  if (body && typeof body === 'object' && 'code' in body) {
    if (body.code === 0) return body.data
    throw new ApiError(body.code, body.msg || '请求失败', body.traceId)
  }
  return body as unknown as T
}

// 2001：清掉本地登录态并跳登录页（登录页本身不跳，避免死循环）
let onUnauthorized: () => void = () => {
  if (location.pathname.includes('/login')) return
  localStorage.removeItem(TOKEN_KEY)
  location.href = import.meta.env.BASE_URL + 'login'
}
/** 注册 2001 回调（登录页 / 入口设置），例如清 token 并跳登录页。 */
export function setUnauthorizedHandler(fn: () => void) {
  onUnauthorized = fn
}

export const http = axios.create({ baseURL: API_BASE, timeout: 8000 })

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && typeof body === 'object' && 'code' in body && body.code === 2001) {
      onUnauthorized()
    }
    // 拦截器的类型要求返回 AxiosResponse；这里把解包后的 data 伪装成 response，调用方用 get<T>() 拿到的就是 data
    return unwrapEnvelope<unknown>(body) as unknown as typeof response
  },
  (error) => {
    if (error instanceof ApiError) return Promise.reject(error)
    if (error?.response?.status === 404) return Promise.reject(new ApiError(404, '接口不存在'))
    if (error?.code === 'ECONNABORTED' || /timeout/i.test(String(error?.message ?? ''))) {
      return Promise.reject(new ApiError(TIMEOUT_ERROR, '网络异常，请记录卡号后 4 位与时间'))
    }
    return Promise.reject(new ApiError(NET_ERROR, '网络异常，请检查网络后重试'))
  },
)

// 由于拦截器已经把 data 解包，这里的泛型直接表示 data 的类型
export function get<T>(url: string, params?: Record<string, unknown>, config?: AxiosRequestConfig): Promise<T> {
  return http.get(url, { params, ...config }) as Promise<T>
}
export function post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
  return http.post(url, data, config) as Promise<T>
}
export function put<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
  return http.put(url, data, config) as Promise<T>
}

/** 分页返回结构（文档 7.1）。 */
export interface PageResult<T> {
  list: T[]
  total: number
  pageNo: number
  pageSize: number
}
