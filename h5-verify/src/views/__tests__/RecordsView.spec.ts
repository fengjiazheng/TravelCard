import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verify', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/verify')>()
  return { ...actual, fetchRecords: vi.fn(), cancelRecord: vi.fn() }
})
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  alertDialog: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { cancelRecord, fetchRecords, type VerifyRecord } from '../../api/verify'
import { toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import { todayStr } from '../../utils/verify-status'
import RecordsView from '../RecordsView.vue'
import { cleanUp, click, createRouterMock, flush, mountView, text } from '../../test/helpers'

const mockedFetch = vi.mocked(fetchRecords)
const mockedCancel = vi.mocked(cancelRecord)
const mockedToast = vi.mocked(toast)

const rows: VerifyRecord[] = [
  { recordId: 1, verifyTime: '2026-11-26 09:12:33', holderMask: '张*', cardNoTail: '1234', verifyType: 1, status: 1, canCancel: true, operatorName: '张师傅' },
  { recordId: 2, verifyTime: '2026-11-26 09:08:14', holderMask: '李*', cardNoTail: '8821', verifyType: 2, status: 1, canCancel: false, operatorName: '张师傅' },
  { recordId: 3, verifyTime: '2026-11-26 08:41:55', holderMask: '赵*', cardNoTail: '9016', verifyType: 1, status: 2, canCancel: false, operatorName: '张师傅' },
]

describe('RecordsView（V5 当日记录与撤销）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedFetch.mockReset().mockResolvedValue(rows)
    mockedCancel.mockReset().mockResolvedValue(true)
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('检票员：按今天、只看本人加载（all=false），渲染列表与汇总', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mountView(RecordsView)
    await flush()
    expect(mockedFetch).toHaveBeenCalledWith({ date: todayStr(), all: false })
    const t = text()
    expect(t).toContain('仅显示本人经手记录')
    expect(t).toContain('张*')
    expect(t).toContain('手输卡号')
    expect(t).toContain('已撤销')
    expect(t).toContain('张师傅')
    expect(text()).not.toContain('¥')
  })

  it('canCancel=false 不显示撤销，显示「超时」；canCancel=true 显示撤销', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mountView(RecordsView)
    await flush()
    const cancelButtons = Array.from(document.querySelectorAll('button')).filter((b) => b.textContent?.trim() === '撤销')
    expect(cancelButtons).toHaveLength(1)
    expect(text()).toContain('超时')
  })

  it('景区管理员：默认 all=true，可切换为只看本人', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 2 })
    mountView(RecordsView)
    await flush()
    expect(mockedFetch).toHaveBeenLastCalledWith({ date: todayStr(), all: true })
    const toggle = Array.from(document.querySelectorAll('.seg button')).find((b) => b.textContent?.trim() === '只看本人') as HTMLButtonElement
    toggle.click()
    await flush()
    expect(mockedFetch).toHaveBeenLastCalledWith({ date: todayStr(), all: false })
  })

  it('撤销：必须选原因；确认后 POST cancel（reason + remark + requestId）并刷新', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mountView(RecordsView)
    await flush()
    const cancel = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === '撤销') as HTMLButtonElement
    cancel.click()
    await flush()
    expect(text()).toContain('撤销核销')
    const submit = Array.from(document.querySelectorAll('.sheet button')).find((b) => b.textContent?.includes('确认撤销')) as HTMLButtonElement
    submit.click()
    await flush()
    expect(text()).toContain('请选择撤销原因')
    expect(mockedCancel).not.toHaveBeenCalled()
    const reasonBtn = Array.from(document.querySelectorAll('.sheet .reason')).find((b) => b.textContent?.includes('游客未入园')) as HTMLButtonElement
    reasonBtn.click()
    await flush()
    submit.click()
    await flush()
    expect(mockedCancel).toHaveBeenCalledTimes(1)
    const [id, body] = mockedCancel.mock.calls[0]
    expect(id).toBe(1)
    expect(body).toMatchObject({ reason: '未入园' })
    expect(body.requestId).toMatch(/^[0-9a-f-]{36}$/)
    expect(mockedFetch).toHaveBeenCalledTimes(2)
    expect(mockedToast).toHaveBeenCalledWith('已撤销该笔核销')
    expect(text()).not.toContain('撤销核销')
  })

  it('1001 超过 10 分钟：提示并保留弹层', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedCancel.mockRejectedValueOnce(new ApiError(1001, 'param invalid'))
    mountView(RecordsView)
    await flush()
    const cancel = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === '撤销') as HTMLButtonElement
    cancel.click()
    await flush()
    ;(Array.from(document.querySelectorAll('.sheet .reason'))[0] as HTMLButtonElement).click()
    await flush()
    ;(Array.from(document.querySelectorAll('.sheet button')).find((b) => b.textContent?.includes('确认撤销')) as HTMLButtonElement).click()
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('已超过 10 分钟，请联系运营处理')
    expect(text()).toContain('撤销核销')
  })

  it('空列表：说清是什么没有', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedFetch.mockResolvedValueOnce([])
    mountView(RecordsView)
    await flush()
    expect(text()).toContain('这一天还没有核销记录')
  })
})
