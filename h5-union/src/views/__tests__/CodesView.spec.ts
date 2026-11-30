import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/order')>()
  return { ...actual, fetchOrder: vi.fn(), fetchProgress: vi.fn() }
})
vi.mock('../../api/codes', () => ({ fetchCodes: vi.fn(), exportCodes: vi.fn(), exportStatement: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn().mockResolvedValue(true),
  loading: vi.fn(),
  hideLoading: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { fetchOrder, fetchProgress } from '../../api/order'
import { exportCodes, fetchCodes } from '../../api/codes'
import { toast } from '../../utils/feedback'
import CodesViewPage from '../CodesView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedProgress = vi.mocked(fetchProgress)
const mockedOrder = vi.mocked(fetchOrder)
const mockedCodes = vi.mocked(fetchCodes)
const mockedExport = vi.mocked(exportCodes)
const mockedToast = vi.mocked(toast)

type VM = {
  onLoad: () => Promise<void>
  onExport: () => Promise<void>
  onTabChange: () => void
  codes: Array<{ codeMask: string; status: number }>
  finished: boolean
  summary: { unused?: number; used?: number; invalid?: number }
}

describe('CodesView（G4 兑换码）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedProgress.mockReset().mockResolvedValue({
      cardQty: 20000,
      activatedCount: 12860,
      unactivatedCount: 7140,
      verifyCount: 7716,
      activationRate: 0.643,
      redeemExpireDate: '2027-03-31',
      codesSummary: { unused: 7140, used: 12860, invalid: 0 },
    })
    mockedOrder.mockReset().mockResolvedValue({ id: 5, orderNo: 'GH20261126001', cardQty: 20000, status: 2, deliverMode: 1 })
    mockedCodes.mockReset().mockResolvedValue({ list: [{ id: 1, codeMask: 'K7****3BFD', status: 0, usedDate: null, invalidReason: null }, { id: 2, codeMask: 'AB****CD', status: 2, usedDate: null, invalidReason: '领取后 90 天未实名已作废' }], total: 2 })
    mockedExport.mockReset().mockResolvedValue(undefined)
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('概览：生成数量 / 兑换截止 / 已使用 / 未使用 / 已作废；掩码列表与作废原因', async () => {
    const wrapper = mountView(CodesViewPage, { routerMock: createRouterMock({ path: '/orders/5/codes', params: { id: '5' } }) })
    await flush()
    expect(mockedProgress).toHaveBeenCalledWith(5)
    expect(mockedCodes.mock.calls[0][0]).toBe(5)
    const text = wrapper.text()
    expect(text).toContain('GH20261126001')
    expect(text).toContain('20,000')
    expect(text).toContain('2027-03-31')
    expect(text).toContain('12,860')
    expect(text).toContain('7,140')
    expect(text).toContain('K7****3BFD')
    expect(text).toContain('AB****CD')
    expect(text).toContain('领取后 90 天未实名已作废')
    expect(text).toContain('兑换后 90 天内要完成实名，逾期作废，不退款')
    expect(text).not.toContain('K7M2') // 完整码不出现
  })

  it('生成数量 = 已生成的码总数（未使用 + 已使用 + 已作废），不是采购卡量', async () => {
    mockedProgress.mockResolvedValue({
      cardQty: 1000,
      activatedCount: 0,
      unactivatedCount: 1000,
      verifyCount: 0,
      activationRate: 0,
      redeemExpireDate: '2027-03-31',
      codesSummary: { unused: 1, used: 0, invalid: 0 },
    })
    const wrapper = mountView(CodesViewPage, { routerMock: createRouterMock({ path: '/orders/5/codes', params: { id: '5' } }) })
    await flush()
    const row = wrapper.findAll('.row').find((r) => r.text().includes('生成数量'))
    expect(row?.text()).toContain('1 个')
    expect(row?.text()).not.toContain('1,000')
  })

  it('按状态筛选（重置分页重新加载）；掩码搜索', async () => {
    const wrapper = mountView(CodesViewPage, { routerMock: createRouterMock({ path: '/orders/5/codes', params: { id: '5' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    mockedCodes.mockClear()
    vm.onTabChange()
    expect(mockedCodes).toHaveBeenCalledWith(5, { status: '', keyword: '', pageNo: 1, pageSize: 20 })
  })

  it('导出：二次确认 → #48（文件名 兑换码_{单号}_{YYYYMMDDHHmm}.xlsx）；1001 展示 msg', async () => {
    const wrapper = mountView(CodesViewPage, { routerMock: createRouterMock({ path: '/orders/5/codes', params: { id: '5' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onExport()
    expect(mockedExport).toHaveBeenCalledWith(5, expect.stringMatching(/^兑换码_GH20261126001_\d{12}\.xlsx$/))
    mockedExport.mockRejectedValueOnce(new ApiError(1001, '未付款确认，暂不能导出'))
    await vm.onExport()
    expect(mockedToast).toHaveBeenCalledWith('未付款确认，暂不能导出')
  })

  it('触底加载与 finished', async () => {
    const page = (n: number) => ({ list: Array.from({ length: 20 }, (_, i) => ({ id: n * 100 + i, codeMask: `K${n}${i}****9XQA`, status: 0 })), total: 45 })
    mockedCodes.mockImplementation(async (id, p) => page(p.pageNo))
    const wrapper = mountView(CodesViewPage, { routerMock: createRouterMock({ path: '/orders/5/codes', params: { id: '5' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(mockedCodes).toHaveBeenCalledTimes(1)
    await vm.onLoad()
    expect(vm.finished).toBe(false)
    await vm.onLoad()
    await vm.onLoad()
    expect(vm.finished).toBe(true)
  })
})
