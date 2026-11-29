import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { ApiError, get, post } from '../http'
import { confirmStatement, exportStatement, fetchStatement, fetchStatementItems, fetchStatements, objectStatement } from '../settle'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)

describe('api/settle', () => {
  beforeEach(() => {
    mockedGet.mockReset()
    mockedPost.mockReset()
  })
  afterEach(() => {
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('fetchStatements → GET /settle/statements', async () => {
    mockedGet.mockResolvedValue([])
    await fetchStatements()
    expect(mockedGet).toHaveBeenCalledWith('/settle/statements')
  })

  it('fetchStatement → GET /settle/statements/{id}', async () => {
    mockedGet.mockResolvedValue({ id: 1 })
    await fetchStatement(7)
    expect(mockedGet).toHaveBeenCalledWith('/settle/statements/7')
  })

  it('fetchStatementItems → GET /settle/statements/{id}/items，itemType 可选', async () => {
    mockedGet.mockResolvedValue({ list: [], total: 0 })
    await fetchStatementItems(7, { pageNo: 2, pageSize: 20, itemType: 1 })
    expect(mockedGet).toHaveBeenCalledWith('/settle/statements/7/items', { pageNo: 2, pageSize: 20, itemType: 1 })
    mockedGet.mockClear()
    await fetchStatementItems(7, { pageNo: 1, pageSize: 20, itemType: null })
    expect(mockedGet).toHaveBeenCalledWith('/settle/statements/7/items', { pageNo: 1, pageSize: 20 })
  })

  it('confirmStatement → POST {requestId}', async () => {
    mockedPost.mockResolvedValue(true)
    await confirmStatement(7, 'rid')
    expect(mockedPost).toHaveBeenCalledWith('/settle/statements/7/confirm', { requestId: 'rid' })
  })

  it('objectStatement → POST {recordIds, reason, requestId}', async () => {
    mockedPost.mockResolvedValue(true)
    await objectStatement(7, { recordIds: [88123, 88124], reason: '现场无对应游客', requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/settle/statements/7/objection', { recordIds: [88123, 88124], reason: '现场无对应游客', requestId: 'rid' })
  })

  it('exportStatement → 以 blob 拿文件流（带 Authorization），再触发下载', async () => {
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    mockedGet.mockResolvedValue(new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
    await exportStatement(7, '结算明细_娘子关_2026-11.xlsx')
    expect(mockedGet).toHaveBeenCalledWith('/settle/statements/7/export', undefined, { responseType: 'blob' })
    expect(createObjectURL).toHaveBeenCalledTimes(1)
  })

  it('exportStatement：后端以 JSON 返回业务错误时抛 ApiError，不保存文件', async () => {
    const createObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    mockedGet.mockResolvedValue(new Blob([JSON.stringify({ code: 2002, msg: '非本景区' })], { type: 'application/json' }))
    await expect(exportStatement(7, 'x.xlsx')).rejects.toBeInstanceOf(ApiError)
    await expect(exportStatement(7, 'x.xlsx')).rejects.toMatchObject({ code: 2002 })
    expect(createObjectURL).not.toHaveBeenCalled()
  })
})
