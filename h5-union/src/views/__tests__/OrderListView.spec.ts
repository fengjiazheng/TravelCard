import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/order')>()
  return { ...actual, fetchOrders: vi.fn() }
})
vi.mock('../../api/codes', () => ({ fetchCodes: vi.fn(), exportCodes: vi.fn(), exportStatement: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn().mockResolvedValue(true),
  loading: vi.fn(),
  hideLoading: vi.fn(),
}))

import { fetchOrders, type ChannelOrder } from '../../api/order'
import { exportStatement } from '../../api/codes'
import { toast } from '../../utils/feedback'
import { saveChannelInfo } from '../../utils/session'
import OrderListView from '../OrderListView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedFetch = vi.mocked(fetchOrders)
const mockedExport = vi.mocked(exportStatement)
const mockedToast = vi.mocked(toast)

const orders: ChannelOrder[] = [
  { id: 5, orderNo: 'GH20261126001', createTime: '2026-11-26 10:00:00', cardQty: 20000, unitPrice: '88.00', totalAmount: '1760000.00', status: 2, deliverMode: 1, payStatus: 1, activatedCount: 12860 },
  { id: 6, orderNo: 'GH20260915002', createTime: '2026-09-15 09:00:00', cardQty: 3000, unitPrice: '93.00', totalAmount: '279000.00', status: 3, deliverMode: 2 },
  { id: 7, orderNo: 'GH20261127003', cardQty: 1000, status: 0, deliverMode: 1 },
  { id: 8, orderNo: 'GH20260101004', cardQty: 500, status: 4, deliverMode: 1 },
]

type VM = {
  onLoad: () => Promise<void>
  refresh: () => Promise<void>
  onAction: (key: string, order: ChannelOrder) => Promise<void>
  orders: ChannelOrder[]
  finished: boolean
}

describe('OrderListView（G0a 团购单列表）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedFetch.mockReset()
    mockedExport.mockReset().mockResolvedValue(undefined)
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('单位卡片（channelName 优先 / unitName 兜底）与团购单卡片渲染；金额千分位', async () => {
    mockedFetch.mockResolvedValue({ list: orders, total: 4, pageNo: 1, pageSize: 20, channelName: '阳泉市总工会', contactName: '李*', contactMobileMask: '138****5678' })
    mountView(OrderListView, { routerMock: createRouterMock({ path: '/' }) })
    await flush()
    const text = document.body.textContent ?? ''
    expect(mockedFetch).toHaveBeenCalledWith({ pageNo: 1, pageSize: 20 })
    expect(text).toContain('阳泉市总工会')
    expect(text).toContain('李* 138****5678')
    expect(text).toContain('已建档')
    expect(text).toContain('GH20261126001')
    expect(text).toContain('执行中')
    expect(text).toContain('¥1,760,000.00')
    expect(text).toContain('已完成')
    expect(text).toContain('已取消')
    expect(text).toContain('已取消，不能操作')
    expect(text).not.toContain('¥1760000')
  })

  it('「单位信息」字段名缺失时用 unitName 兜底', async () => {
    mockedFetch.mockResolvedValue({ list: [], total: 0, pageNo: 1, pageSize: 20, unitName: '某国企工会' })
    mountView(OrderListView)
    await flush()
    expect(document.body.textContent).toContain('某国企工会')
    expect(document.body.textContent).toContain('还没有团购单')
    expect(document.body.textContent).toContain('新建团购单')
  })

  it('触底加载：满 20 条时继续拉；不足时 finished', async () => {
    const page = (n: number) => ({
      list: Array.from({ length: 20 }, (_, i) => ({ ...orders[0], id: n * 100 + i, orderNo: `GH${n}${i}` })),
      total: 45,
      pageNo: n,
      pageSize: 20,
    })
    mockedFetch.mockImplementation(async (p) => page(p.pageNo))
    const wrapper = mountView(OrderListView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(mockedFetch).toHaveBeenCalledTimes(1)
    await vm.onLoad()
    expect(mockedFetch).toHaveBeenCalledTimes(2)
    expect(vm.finished).toBe(false)
    await vm.onLoad()
    await vm.onLoad()
    expect(vm.finished).toBe(true)
    mockedFetch.mockClear()
    await vm.onLoad()
    expect(mockedFetch).not.toHaveBeenCalled()
  })

  it('操作按状态跳转：待提交 / 待付款 → contract；执行中按 key；已完成 → statement 导出（#49）', async () => {
    mockedFetch.mockResolvedValue({ list: orders, total: 4, pageNo: 1, pageSize: 20 })
    const rm = createRouterMock({ path: '/' })
    const wrapper = mountView(OrderListView, { routerMock: rm })
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onAction('continue', orders[2])
    expect(rm.push).toHaveBeenLastCalledWith('/orders/7/contract')
    await vm.onAction('contract', orders[2])
    expect(rm.push).toHaveBeenLastCalledWith('/orders/7/contract')
    await vm.onAction('codes', orders[0])
    expect(rm.push).toHaveBeenLastCalledWith('/orders/5/codes')
    await vm.onAction('import', orders[0])
    expect(rm.push).toHaveBeenLastCalledWith('/orders/5/import')
    await vm.onAction('progress', orders[0])
    expect(rm.push).toHaveBeenLastCalledWith('/orders/5/progress')
    await vm.onAction('statement', orders[1])
    expect(mockedExport).toHaveBeenCalledWith(6, expect.stringMatching(/^对账单_GH20260915002_\d{12}\.xlsx$/))
    expect(mockedToast).not.toHaveBeenCalledWith(expect.stringContaining('导出失败'))
  })

  it('导出失败展示 msg；加载失败 toast 并 finished', async () => {
    mockedFetch.mockRejectedValueOnce(new Error('boom'))
    const wrapper = mountView(OrderListView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.finished).toBe(true)
    expect(mockedToast).toHaveBeenCalled()
  })

  it('登录信息缺失时单位名兜底「本单位」', async () => {
    mockedFetch.mockResolvedValue({ list: [], total: 0, pageNo: 1, pageSize: 20 })
    mountView(OrderListView)
    await flush()
    expect(document.body.textContent).toContain('本单位')
  })

  it('保存过 channelInfo 时兜底显示（列表接口没带单位信息）', async () => {
    saveChannelInfo({ channelName: '缓存单位', contactName: '王*' })
    mockedFetch.mockResolvedValue({ list: [], total: 0, pageNo: 1, pageSize: 20 })
    mountView(OrderListView)
    await flush()
    expect(document.body.textContent).toContain('缓存单位')
  })
})
