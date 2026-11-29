import { post } from './http'

/** 公共上传（#98）与名单导入（#46）：都是 multipart，超时放宽到 60 秒 */

export type UploadBizType = 'student_verify' | 'contract' | 'voucher' | 'merchant'

export interface UploadResult {
  url: string
  expiresIn?: number
}

export const UPLOAD_TIMEOUT = 60000

/** #98 POST /upload：multipart { file, bizType }；1001（格式 / 大小不符） */
export function uploadFile(file: File, bizType: UploadBizType): Promise<UploadResult> {
  const form = new FormData()
  form.append('file', file)
  form.append('bizType', bizType)
  return post<UploadResult>('/upload', form, { timeout: UPLOAD_TIMEOUT })
}

export interface ImportErrorRow {
  row?: number
  reason?: string
  /** 脱敏值 */
  value?: string
}

export interface ImportResult {
  total?: number
  success?: number
  failed?: number
  errors?: ImportErrorRow[]
  errorFileUrl?: string | null
}

/** #46 POST /channel/import：multipart { file, orderId }；1001（未付款确认 / 文件格式不符） */
export function importRoster(orderId: number | string, file: File): Promise<ImportResult> {
  const form = new FormData()
  form.append('file', file)
  form.append('orderId', String(orderId))
  return post<ImportResult>('/channel/import', form, { timeout: UPLOAD_TIMEOUT })
}
