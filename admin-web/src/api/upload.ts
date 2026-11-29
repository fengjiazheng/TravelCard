import { post } from './http'

/**
 * 文件上传（文档 #98）：POST /upload，multipart { file, bizType } → { url, expiresIn }。
 * 先取 URL 再随业务接口提交；返回的 url 形如 /files/xxx.png，原样使用。
 */

export type UploadBizType = 'student_verify' | 'contract' | 'voucher' | 'merchant'

export interface UploadResult {
  url: string
  /** 签名链接有效期（秒） */
  expiresIn?: number
}

/** 上传超时放宽到 60 秒（http.ts 默认 8 秒，大文件会超时）。 */
export const UPLOAD_TIMEOUT = 60000

export function uploadFile(file: File, bizType: UploadBizType): Promise<UploadResult> {
  const form = new FormData()
  form.append('file', file)
  form.append('bizType', bizType)
  return post<UploadResult>('/upload', form, { timeout: UPLOAD_TIMEOUT })
}
