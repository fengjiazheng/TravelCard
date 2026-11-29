import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verifyRecord', () => ({ fetchVerifyRecords: vi.fn(), reviewVerifyRecord: vi.fn(), supplementVerifyRecord: vi.fn() }))
vi.mock('../../api/verifyAccount', () => ({ fetchVerifyAccounts: vi.fn(), createVerifyAccount: vi.fn(), verifyAccountAction: vi.fn() }))
vi.mock('../../api/merchant', () => ({ fetchMerchants: vi.fn(), createMerchant: vi.fn(), updateMerchant: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { fetchVerifyRecords, reviewVerifyRecord, supplementVerifyRecord } from '../../api/verifyRecord'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import { defaultRecordRange } from '../../utils/ops'
import VerifyRecordsView from '../VerifyRecordsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchVerifyRecords)
const mockedReview = vi.mocked(reviewVerifyRecord)
const mockedSupplement = vi.mocked(supplementVerifyRecord)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const rows = [
  { recordId: 88123, verifyTime: '2026-11-26 09:12:33', cardNoTail: '1234', holderMask: '张*', merchantName: '娘子关景区', verifyType: 1, settlePrice: '25.00', settleExclude: 0, status: 1, operatorName: '张师傅', statementId: null },
  { recordId: 88124, verifyTime: '2026-11-25 15:02:41', cardNoTail: '5520', holderMask: '周*', merchantName: '娘子关景区', verifyType: 1, settlePrice: '25.00', settleExclude: 1, status: 1, operatorName: '张师傅', statementId: 7 },
  { recordId: 88125, verifyTime: '2026-11-25 11:30:12', cardNoTail: '6631', holderMask: '吴*', merchantName: '翠枫山', verifyType: 1, settlePrice: '18.00', settleExclude: 0, status: 2, operatorName: '孙师傅' },
]

type VM = {
  load: () => Promise<void>
  openDetail: (r: { recordId: number }) => void
  openReview: (r: { recordId: number; cardNoTail: string; statementId?: number | null }, s: 0 | 1) => void
  submitReview: () => Promise<void>
  openSupplement: () => void
  submitSupplement: () => Promise<void>
  reviewForm: Record<string, any>
  supplementForm: Record<string, any>
  filters: Record<string, any>
}

describe('VerifyRecordsView（B8 核销记录 / 复核 / 补录）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedFetch.mockReset().mockResolvedValue({ list: rows, total: 3, pageNo: 1, pageSize: 20 })
    mockedReview.mockReset().mockResolvedValue(true)
    mockedSupplement.mockReset().mockResolvedValue({ recordId: 1, settleMonth: '2026-11' })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('默认时间范围 = 昨天至今天；列表渲染；route.query.statementId 预置关联结算单', async () => {
    const wrapper = mountPage(VerifyRecordsView, { routerMock: createRouterMock({ path: '/verify-records', query: { statementId: '7' } }) })
    await flush()
    const range = defaultRecordRange()
    const q = mockedFetch.mock.calls[0][0]
    expect(q).toMatchObject({ pageNo: 1, pageSize: 20, startTime: range.start, endTime: range.end, statementId: 7 })
    const text = wrapper.text()
    expect(text).toContain('…1234')
    expect(text).toContain('¥25.00')
    expect(text).toContain('不计费')
    expect(text).toContain('已撤销')
    expect(text).toContain('张师傅')
    const vm = wrapper.vm as unknown as VM
    expect(vm.filters.statementId).toBe(7)
  })

  it('标记不计费：原因必填 + 可关联结算单 → #77；恢复计费 settleExclude=0', async () => {
    const wrapper = mountPage(VerifyRecordsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openReview(rows[0], 1)
    await vm.submitReview()
    expect(mockedReview).not.toHaveBeenCalled()
    Object.assign(vm.reviewForm, { reason: '现场无对应游客', statementId: 7 })
    await vm.submitReview()
    expect(mockedReview).toHaveBeenCalledWith(88123, { settleExclude: 1, reason: '现场无对应游客', statementId: 7 })
    expect(mockedSuccess).toHaveBeenCalledWith('已标记不计费')
    vm.openReview(rows[1], 0)
    await vm.submitReview()
    expect(mockedReview).toHaveBeenCalledWith(88124, { settleExclude: 0, reason: undefined, statementId: 7 })
    expect(mockedSuccess).toHaveBeenCalledWith('已恢复计费')
  })

  it('后台补录：时间越界（今天 / 31 天前）被拦截；原因必填；二次确认后提交并提示归属月份', async () => {
    const wrapper = mountPage(VerifyRecordsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openSupplement()
    const today = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    const todayStr = `${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())} 10:00:00`
    Object.assign(vm.supplementForm, { merchantId: 3, cardNo: 'yq2600003372', verifyTime: todayStr, reason: '断网 · 纸质登记表 #037' })
    await vm.submitSupplement()
    expect(mockedConfirm).not.toHaveBeenCalled()
    expect(mockedSupplement).not.toHaveBeenCalled()
    Object.assign(vm.supplementForm, { verifyTime: '', reason: '' })
    await vm.submitSupplement()
    expect(mockedSupplement).not.toHaveBeenCalled()
    // 昨天 16:20 一定在窗口内
    const y = new Date(Date.now() - 86400000)
    Object.assign(vm.supplementForm, { verifyTime: `${y.getFullYear()}-${pad(y.getMonth() + 1)}-${pad(y.getDate())} 16:20:00`, reason: '断网 · 纸质登记表 #037' })
    await vm.submitSupplement()
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('确认补录'), '补录核销', expect.anything())
    expect(mockedSupplement).toHaveBeenCalledWith({ cardNo: 'YQ2600003372', merchantId: 3, verifyTime: expect.stringMatching(/^\d{4}-\d{2}-\d{2} 16:20:00$/), reason: '断网 · 纸质登记表 #037', requestId: expect.stringMatching(/^[0-9a-f-]{36}$/) })
    expect(mockedSuccess).toHaveBeenCalledWith('已补录，计入 2026-11 结算')
  })

  it('财务看不到补录 / 复核按钮', async () => {
    saveAdminSession({ token: 't', roleCode: 'FINANCE' })
    const wrapper = mountPage(VerifyRecordsView)
    await flush()
    const labels = wrapper.findAll('button').map((b) => b.text())
    expect(labels.some((l) => l.includes('补录'))).toBe(false)
    expect(labels.some((l) => l.includes('标记不计费'))).toBe(false)
    expect(labels.some((l) => l.includes('恢复计费'))).toBe(false)
    const vm = wrapper.vm as unknown as VM
    vm.openReview(rows[0], 1)
    vm.openSupplement()
    expect(vm.reviewForm.id).toBe(0)
    expect(vm.supplementForm.requestId).toBe('')
  })

  it('详情抽屉列出全部字段', async () => {
    const wrapper = mountPage(VerifyRecordsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openDetail(rows[0])
    await flush()
    const text = wrapper.text()
    expect(text).toContain('核销记录')
    expect(text).toContain('88123')
    expect(text).toContain('扫码')
  })
})
