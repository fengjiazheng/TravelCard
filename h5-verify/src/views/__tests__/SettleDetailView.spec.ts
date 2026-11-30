import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/settle', () => ({
  fetchStatement: vi.fn(),
  fetchStatementItems: vi.fn(),
  confirmStatement: vi.fn(),
  objectStatement: vi.fn(),
  exportStatement: vi.fn(),
}))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
  loading: vi.fn(),
  hideLoading: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { confirmStatement, exportStatement, fetchStatement, fetchStatementItems, objectStatement } from '../../api/settle'
import { alertDialog, confirmDialog, toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import SettleDetailView from '../SettleDetailView.vue'
import { cleanUp, click, createRouterMock, flush, mountView, text } from '../../test/helpers'

const mockedStatement = vi.mocked(fetchStatement)
const mockedItems = vi.mocked(fetchStatementItems)
const mockedConfirmApi = vi.mocked(confirmStatement)
const mockedObjectApi = vi.mocked(objectStatement)
const mockedExportApi = vi.mocked(exportStatement)
const mockedConfirm = vi.mocked(confirmDialog)
const mockedAlert = vi.mocked(alertDialog)
const mockedToast = vi.mocked(toast)

const items = [
  { recordId: 88123, itemType: 1, verifyTime: '2026-11-26 09:12:33', cardNoTail: '1234', holderMask: '张*', operatorName: '张师傅', amount: '25.00' },
  { recordId: 88201, itemType: 1, verifyTime: '2026-11-25 15:02:41', cardNoTail: '5520', holderMask: '周*', operatorName: '张师傅', amount: '25.00' },
  { itemType: 2, verifyTime: '2026-11-26 00:00:00', cardNoTail: '3372', holderMask: '孙*', operatorName: '后台补录', amount: '-18.00', remark: '不计费' },
]

function mountDetail(status = 1) {
  mockedStatement.mockResolvedValue({
    id: 7,
    settleMonth: '2026-11',
    merchantName: '娘子关景区',
    verifyCount: 812,
    unitPrice: '25.00',
    countAmount: '20300.00',
    adjustAmount: '0.00',
    capDeduction: '-3860.00',
    payableAmount: '16440.00',
    status,
    confirmDeadline: '2026-12-10',
    cancelledCount: 3,
    version: 1,
  })
  mockedItems.mockResolvedValue({ list: items, total: 3 })
  const rm = createRouterMock({ path: '/settle/7', params: { id: '7' } })
  return { rm, wrapper: mountView(SettleDetailView, { routerMock: rm }) }
}

function button(label: string): HTMLButtonElement | undefined {
  return Array.from(document.querySelectorAll('button')).find((x) => x.textContent?.trim() === label)
}

describe('SettleDetailView（V7 结算单详情）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 2 })
    mockedStatement.mockReset()
    mockedItems.mockReset()
    mockedConfirmApi.mockReset().mockResolvedValue(true)
    mockedObjectApi.mockReset().mockResolvedValue(true)
    mockedExportApi.mockReset().mockResolvedValue(undefined)
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedAlert.mockReset().mockResolvedValue(undefined)
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('渲染结算单构成（含已撤销笔数）与明细（含计入结算标签）', async () => {
    mountDetail(1)
    await flush()
    const t = text()
    expect(mockedStatement).toHaveBeenCalledWith(7)
    expect(mockedItems).toHaveBeenCalledWith(7, { pageNo: 1, pageSize: 20, itemType: null })
    expect(t).toContain('¥25.00')
    expect(t).toContain('¥20,300.00')
    expect(t).toContain('812 次 × ¥25.00')
    expect(t).toContain('−¥3,860.00')
    expect(t).toContain('¥16,440.00')
    expect(t).toContain('已撤销 3 笔，不计入结算')
    expect(t).toContain('1234')
    expect(t).toContain('张*')
    expect(t).toContain('计入结算')
    expect(t).toContain('不计入结算')
    expect(t).toContain('核销明细')
    expect(t).toContain('红字冲减')
    expect(t).toContain('待确认')
  })

  it('status=1 显示「确认结算单」「提异议」「下载对账明细」', async () => {
    mountDetail(1)
    await flush()
    expect(button('确认结算单')).toBeDefined()
    expect(button('提异议')).toBeDefined()
    expect(button('下载对账明细')).toBeDefined()
  })

  it('status≠1 不显示确认 / 提异议按钮，只保留下载', async () => {
    mountDetail(2)
    await flush()
    const labels = Array.from(document.querySelectorAll('.dock button')).map((b) => b.textContent?.trim())
    expect(labels).toEqual(['下载对账明细'])
  })

  it('确认：二次确认「确认后不可再提异议」→ confirm(requestId) → 成功刷新', async () => {
    const { wrapper } = mountDetail(1)
    await flush()
    mockedStatement.mockClear()
    await click('.dock .btn-primary')
    expect(mockedConfirm).toHaveBeenCalledWith('确认结算单', expect.stringContaining('确认后不可再提异议'), '确认结算单')
    expect(mockedConfirmApi).toHaveBeenCalledTimes(1)
    expect(mockedConfirmApi.mock.calls[0][0]).toBe(7)
    expect(mockedConfirmApi.mock.calls[0][1]).toMatch(/^[0-9a-f-]{36}$/)
    expect(mockedToast).toHaveBeenCalledWith('结算单已确认')
    expect(mockedStatement).toHaveBeenCalledTimes(1)
    expect(wrapper.exists()).toBe(true)
  })

  it('确认时 7001：提示「已逾期，系统已视为确认」并刷新', async () => {
    mountDetail(1)
    await flush()
    mockedConfirmApi.mockRejectedValueOnce(new ApiError(7001, '已过确认截止日'))
    mockedStatement.mockClear()
    await click('.dock .btn-primary')
    expect(mockedToast).toHaveBeenCalledWith('已逾期，系统已视为确认')
    expect(mockedStatement).toHaveBeenCalledTimes(1)
  })

  it('提异议：至少 1 条 + 原因 5~200 字 → objectStatement(recordIds, reason, requestId)', async () => {
    mountDetail(1)
    await flush()
    await click('.dock .btn-ghost')
    expect(text()).toContain('已选 0 条')
    await click('.card .btn-primary')
    expect(text()).toContain('请至少勾选 1 条异议记录')
    const checkboxes = Array.from(document.querySelectorAll('input[type=checkbox]')) as HTMLInputElement[]
    expect(checkboxes).toHaveLength(2) // 红字冲减行没有记录 ID，不可勾选
    checkboxes[0].click()
    await flush()
    expect(text()).toContain('已选 1 条')
    await click('.card .btn-primary')
    expect(text()).toContain('异议原因须为 5~200 字')
    const textarea = document.querySelector('#objection-reason') as HTMLTextAreaElement
    textarea.value = '11-25 下午两笔系统显示核销，现场无对应游客'
    textarea.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    await click('.card .btn-primary')
    expect(mockedConfirm).toHaveBeenCalledWith('提交异议', expect.stringContaining('已勾选 1 条记录'), '提交异议')
    expect(mockedObjectApi).toHaveBeenCalledWith(7, { recordIds: [88123], reason: '11-25 下午两笔系统显示核销，现场无对应游客', requestId: expect.stringMatching(/^[0-9a-f-]{36}$/) })
    expect(mockedAlert).toHaveBeenCalledWith('异议已提交', expect.stringContaining('3 个工作日内复核'), '知道了')
    expect(text()).not.toContain('已选')
  })

  it('提异议时 7002：展示 msg 并刷新', async () => {
    mountDetail(1)
    await flush()
    await click('.dock .btn-ghost')
    ;(document.querySelector('input[type=checkbox]') as HTMLInputElement).click()
    await flush()
    const textarea = document.querySelector('#objection-reason') as HTMLTextAreaElement
    textarea.value = '现场无对应游客，申请复核'
    textarea.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    mockedObjectApi.mockRejectedValueOnce(new ApiError(7002, '当前状态不允许该操作'))
    mockedStatement.mockClear()
    await click('.card .btn-primary')
    expect(mockedToast).toHaveBeenCalledWith('当前状态不允许该操作')
    expect(mockedStatement).toHaveBeenCalledTimes(1)
  })

  it('导出：文件名按附录 D.5', async () => {
    mountDetail(1)
    await flush()
    const exportBtn = Array.from(document.querySelectorAll('.dock button')).find((b) => b.textContent?.includes('下载对账明细')) as HTMLButtonElement
    exportBtn.click()
    await flush()
    expect(mockedExportApi).toHaveBeenCalledWith(7, '结算明细_娘子关景区_2026-11_v1.xlsx')
  })

  it('2002 非本景区：提示并返回', async () => {
    mockedStatement.mockRejectedValueOnce(new ApiError(2002, '非本景区'))
    mockedItems.mockResolvedValue({ list: [], total: 0 })
    const rm = createRouterMock({ path: '/settle/7', params: { id: '7' } })
    mountView(SettleDetailView, { routerMock: rm })
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('非本景区')
    expect(rm.back).toHaveBeenCalled()
  })
})
