import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { get, post } from '../http'
import { login, sendSms } from '../auth'
import { createOrder, fetchOrder, fetchOrders, fetchProgress, saveContract, saveInvoice, submitOrder } from '../order'
import { exportCodes, fetchCodes, exportStatement } from '../codes'
import { UPLOAD_TIMEOUT, importRoster, uploadFile } from '../upload'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)

beforeEach(() => {
  mockedGet.mockReset().mockResolvedValue({})
  mockedPost.mockReset().mockResolvedValue({})
})

describe('api/auth', () => {
  it('sendSms → POST /channel/sms {mobile, inviteCode}', async () => {
    await sendSms('13800005678', 'YQGH001')
    expect(mockedPost).toHaveBeenCalledWith('/channel/sms', { mobile: '13800005678', inviteCode: 'YQGH001' })
  })
  it('login → POST /channel/login {mobile, smsCode, inviteCode}', async () => {
    await login('13800005678', '482913', 'YQGH001')
    expect(mockedPost).toHaveBeenCalledWith('/channel/login', { mobile: '13800005678', smsCode: '482913', inviteCode: 'YQGH001' })
  })
})

describe('api/order', () => {
  it('fetchOrders → GET /channel/orders {pageNo, pageSize}', async () => {
    await fetchOrders({ pageNo: 2, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/channel/orders', { pageNo: 2, pageSize: 20 })
  })
  it('fetchOrder / fetchProgress → GET /channel/orders/{id}[/progress]', async () => {
    await fetchOrder(5)
    expect(mockedGet).toHaveBeenCalledWith('/channel/orders/5')
    await fetchProgress(5)
    expect(mockedGet).toHaveBeenCalledWith('/channel/orders/5/progress')
  })
  it('createOrder → POST /channel/orders {cardQty, deliverMode, requestId}', async () => {
    await createOrder({ cardQty: 20000, deliverMode: 1, requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/channel/orders', { cardQty: 20000, deliverMode: 1, requestId: 'rid' })
  })
  it('submitOrder → POST …/submit {requestId}', async () => {
    await submitOrder(5, 'rid')
    expect(mockedPost).toHaveBeenCalledWith('/channel/orders/5/submit', { requestId: 'rid' })
  })
  it('saveContract → POST …/contract {fileUrl}', async () => {
    await saveContract(5, '/files/c.pdf')
    expect(mockedPost).toHaveBeenCalledWith('/channel/orders/5/contract', { fileUrl: '/files/c.pdf' })
  })
  it('saveInvoice → POST …/invoice {invoiceTitle, invoiceTaxNo, invoiceType}', async () => {
    await saveInvoice(5, { invoiceTitle: '阳泉市总工会', invoiceTaxNo: '11140300XXXXXXXXX', invoiceType: 1 })
    expect(mockedPost).toHaveBeenCalledWith('/channel/orders/5/invoice', { invoiceTitle: '阳泉市总工会', invoiceTaxNo: '11140300XXXXXXXXX', invoiceType: 1 })
  })
})

describe('api/codes', () => {
  it('fetchCodes → GET …/codes，status / keyword 可选', async () => {
    await fetchCodes(5, { status: 1, keyword: 'K7', pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/channel/orders/5/codes', { pageNo: 1, pageSize: 20, status: 1, keyword: 'K7' })
    mockedGet.mockClear()
    await fetchCodes(5, { status: '', keyword: '', pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/channel/orders/5/codes', { pageNo: 1, pageSize: 20 })
  })
  it('exportCodes / exportStatement → 以 blob 拿文件流（带 Authorization），再触发下载', async () => {
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    mockedGet.mockResolvedValue(new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
    await exportCodes(5, '兑换码_GH001_202611271200.xlsx')
    expect(mockedGet.mock.calls[0]).toEqual(['/channel/orders/5/codes/export', undefined, { responseType: 'blob' }])
    await exportStatement(5, '对账单_GH001_202611271200.xlsx')
    expect(mockedGet.mock.calls[1][0]).toBe('/channel/orders/5/statement/export')
    expect(createObjectURL).toHaveBeenCalledTimes(2)
  })
  it('导出接口以 JSON 返回业务错误时抛 ApiError，不保存文件', async () => {
    const createObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    mockedGet.mockResolvedValue(new Blob([JSON.stringify({ code: 1001, msg: '未付款确认' })], { type: 'application/json' }))
    await expect(exportCodes(5, 'x.xlsx')).rejects.toMatchObject({ code: 1001, message: '未付款确认' })
    expect(createObjectURL).not.toHaveBeenCalled()
  })
})

describe('api/upload', () => {
  it('uploadFile → POST /upload multipart {file, bizType}，超时 60000', async () => {
    mockedPost.mockResolvedValue({ url: '/files/c.pdf' })
    await uploadFile(new File(['x'], 'c.pdf', { type: 'application/pdf' }), 'contract')
    const [url, body, config] = mockedPost.mock.calls[0] as [string, FormData, { timeout: number }]
    expect(url).toBe('/upload')
    expect(body.get('bizType')).toBe('contract')
    expect(body.get('file')).toBeInstanceOf(File)
    expect(config.timeout).toBe(UPLOAD_TIMEOUT)
    expect(UPLOAD_TIMEOUT).toBe(60000)
  })
  it('importRoster → POST /channel/import multipart {file, orderId}，超时 60000', async () => {
    mockedPost.mockResolvedValue({ total: 1, success: 1, failed: 0 })
    await importRoster(5, new File(['x'], 'roster.xlsx'))
    const [url, body, config] = mockedPost.mock.calls[0] as [string, FormData, { timeout: number }]
    expect(url).toBe('/channel/import')
    expect(body.get('orderId')).toBe('5')
    expect(body.get('file')).toBeInstanceOf(File)
    expect(config.timeout).toBe(60000)
  })
})
