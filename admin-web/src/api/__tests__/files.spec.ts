import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { ApiError, get, post } from '../http'
import { downloadFile, saveBlob } from '../download'
import { UPLOAD_TIMEOUT, uploadFile } from '../upload'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)

describe('api/upload', () => {
  beforeEach(() => {
    mockedPost.mockReset().mockResolvedValue({ url: '/files/a.png', expiresIn: 900 })
  })

  it('POST /upload：multipart { file, bizType }，超时 60000', async () => {
    const file = new File(['abc'], 'a.png', { type: 'image/png' })
    await expect(uploadFile(file, 'contract')).resolves.toEqual({ url: '/files/a.png', expiresIn: 900 })
    const [url, body, config] = mockedPost.mock.calls[0] as [string, FormData, { timeout: number }]
    expect(url).toBe('/upload')
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('bizType')).toBe('contract')
    expect(body.get('file')).toBeInstanceOf(File)
    expect(config.timeout).toBe(UPLOAD_TIMEOUT)
    expect(UPLOAD_TIMEOUT).toBe(60000)
  })
})

describe('api/download', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('downloadFile：responseType blob → createObjectURL + a.download', async () => {
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    mockedGet.mockResolvedValueOnce(new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
    await downloadFile('/admin/settle/statements/7/export', { a: 1 }, 'x.xlsx')
    expect(mockedGet).toHaveBeenCalledWith('/admin/settle/statements/7/export', { a: 1 }, { responseType: 'blob' })
    expect(createObjectURL).toHaveBeenCalledTimes(1)
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:mock')
  })

  it('后端以 JSON 返回业务错误时抛出原始 ApiError，不保存文件', async () => {
    const createObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    mockedGet.mockResolvedValue(new Blob([JSON.stringify({ code: 2002, msg: '非本景区' })], { type: 'application/json' }))
    await expect(downloadFile('/x', undefined, 'x.xlsx')).rejects.toBeInstanceOf(ApiError)
    await expect(downloadFile('/x', undefined, 'x.xlsx')).rejects.toMatchObject({ code: 2002, message: '非本景区' })
    expect(createObjectURL).not.toHaveBeenCalled()
  })

  it('saveBlob 可从 download.ts 导入使用', () => {
    expect(typeof saveBlob).toBe('function')
  })
})
