import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { get, post } from '../http'
import { VERIFY_TIMEOUT, cancelRecord, fetchCardByCode, fetchCardByNo, fetchRecords, fetchStats, submitVerify } from '../verify'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)

describe('api/verify', () => {
  beforeEach(() => {
    mockedPost.mockReset()
    mockedGet.mockReset()
  })

  it('fetchCardByCode → GET /verify/card，3 秒超时', async () => {
    mockedGet.mockResolvedValue({ cardNoTail: '1234' })
    await fetchCardByCode('YQ2600001234', 'K7M2-9XQA-3BFD')
    expect(mockedGet).toHaveBeenCalledWith('/verify/card', { cardNo: 'YQ2600001234', dynamicCode: 'K7M2-9XQA-3BFD' }, { timeout: VERIFY_TIMEOUT })
    expect(VERIFY_TIMEOUT).toBe(3000)
  })

  it('fetchCardByNo → GET /verify/card/by-no，3 秒超时', async () => {
    mockedGet.mockResolvedValue({ cardNoTail: '1234' })
    await fetchCardByNo('YQ2600001234')
    expect(mockedGet).toHaveBeenCalledWith('/verify/card/by-no', { cardNo: 'YQ2600001234' }, { timeout: 3000 })
  })

  it('submitVerify → POST /verify，带 requestId / verifyType，3 秒超时', async () => {
    mockedPost.mockResolvedValue({ recordId: 1 })
    await submitVerify({ cardNo: 'YQ2600001234', dynamicCode: 'ABC', verifyType: 1, requestId: 'r1' })
    expect(mockedPost).toHaveBeenCalledWith(
      '/verify',
      { cardNo: 'YQ2600001234', dynamicCode: 'ABC', verifyType: 1, requestId: 'r1' },
      { timeout: 3000 },
    )
    mockedPost.mockClear()
    await submitVerify({ cardNo: 'YQ2600001234', dynamicCode: null, verifyType: 2, requestId: 'r2' })
    expect(mockedPost).toHaveBeenCalledWith('/verify', { cardNo: 'YQ2600001234', dynamicCode: null, verifyType: 2, requestId: 'r2' }, { timeout: 3000 })
  })

  it('cancelRecord → POST /verify/{id}/cancel {reason, remark, requestId}', async () => {
    mockedPost.mockResolvedValue(true)
    await cancelRecord(88123, { reason: '误扫', remark: '扫错了', requestId: 'r3' })
    expect(mockedPost).toHaveBeenCalledWith('/verify/88123/cancel', { reason: '误扫', remark: '扫错了', requestId: 'r3' })
  })

  it('fetchRecords → GET /verify/records，date / all 可选', async () => {
    mockedGet.mockResolvedValue([])
    await fetchRecords({ date: '2026-11-26', all: true })
    expect(mockedGet).toHaveBeenCalledWith('/verify/records', { date: '2026-11-26', all: true })
    mockedGet.mockClear()
    await fetchRecords()
    expect(mockedGet).toHaveBeenCalledWith('/verify/records', {})
  })

  it('fetchStats → GET /verify/stats', async () => {
    mockedGet.mockResolvedValue({ todayCount: 1 })
    await fetchStats()
    expect(mockedGet).toHaveBeenCalledWith('/verify/stats')
  })
})
