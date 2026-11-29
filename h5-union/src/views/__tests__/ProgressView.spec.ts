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

import { fetchOrder, fetchProgress } from '../../api/order'
import { exportStatement } from '../../api/codes'
import { formatRate, ratePercent } from '../../utils/status'
import ProgressView from '../ProgressView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedProgress = vi.mocked(fetchProgress)
const mockedExport = vi.mocked(exportStatement)

describe('ProgressView（G5 进度与对账）', () => {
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
    mockedExport.mockReset().mockResolvedValue(undefined)
    // orderNo 来自 #40 的 fetchOrder（页面 onMounted 里第二个请求）
    vi.mocked(fetchOrder).mockReset().mockResolvedValue({ id: 5, orderNo: 'GH20261126001', cardQty: 20000, status: 2, deliverMode: 1 })
  })
  afterEach(cleanUp)

  it('指标：采购卡量 / 已激活 / 未激活 / 已核销；激活率进度条（小数或百分数都能显示）', async () => {
    const wrapper = mountView(ProgressView, { routerMock: createRouterMock({ path: '/orders/5/progress', params: { id: '5' } }) })
    await flush()
    expect(mockedProgress).toHaveBeenCalledWith(5)
    const text = wrapper.text()
    expect(text).toContain('20,000')
    expect(text).toContain('12,860')
    expect(text).toContain('7,140')
    expect(text).toContain('7,716')
    expect(text).toContain('64.3%')
    expect(wrapper.find('.van-progress-stub').attributes('data-pct')).toBe('64.3')

    // 后端给百分数 64.3 的情形
    cleanUp()
    mockedProgress.mockResolvedValueOnce({ cardQty: 100, activatedCount: 50, activationRate: 64.3 })
    const w2 = mountView(ProgressView)
    await flush()
    expect(w2.text()).toContain('64.3%')
    // activationRate 缺失时显示 —
    cleanUp()
    mockedProgress.mockResolvedValueOnce({ cardQty: 100 })
    const w3 = mountView(ProgressView)
    await flush()
    expect(w3.text()).toContain('—')
    expect(formatRate(undefined)).toBe('—')
    expect(ratePercent(undefined)).toBe(0)
  })

  it('下载对账单：二次确认 → #49（文件名 对账单_{单号}_{YYYYMMDDHHmm}.xlsx）', async () => {
    const wrapper = mountView(ProgressView, { routerMock: createRouterMock({ path: '/orders/5/progress', params: { id: '5' } }) })
    await flush()
    const vm = wrapper.vm as unknown as { onExport: () => Promise<void>; orderNo: string }
    // 等 orderNo（来自 #40 的 fetchOrder）就绪
    for (let i = 0; i < 10 && !vm.orderNo; i++) await flush()
    await vm.onExport()
    expect(mockedExport).toHaveBeenCalledWith(5, expect.stringMatching(/^对账单_GH20261126001_\d{12}\.xlsx$/))
  })

  it('对账单说明文案（脱敏 + 内部水印）', async () => {
    const wrapper = mountView(ProgressView)
    await flush()
    const text = wrapper.text()
    expect(text).toContain('卡号后 4 位与脱敏姓名')
    expect(text).toContain('不含完整身份证号')
    expect(text).toContain('内部」水印')
    expect(text).toContain('未激活兑换码可协商转为次年卡')
  })
})
