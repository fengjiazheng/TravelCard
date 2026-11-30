import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/channel', () => ({
  fetchChannels: vi.fn(),
  createChannel: vi.fn(),
  updateChannel: vi.fn(),
  createChannelOrder: vi.fn(),
  payConfirmChannelOrder: vi.fn(),
  generateCodes: vi.fn(),
  fetchChannelOrderCodes: vi.fn(),
  importRoster: vi.fn(),
  fetchChannelOrders: vi.fn(),
}))
vi.mock('../../api/product', () => ({ fetchProducts: vi.fn(), fetchPriceRules: vi.fn(), createProduct: vi.fn(), updateProduct: vi.fn(), savePriceRule: vi.fn() }))
vi.mock('../../api/upload', () => ({ uploadFile: vi.fn(), UPLOAD_TIMEOUT: 60000 }))
vi.mock('../../utils/download', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/download')>()),
  saveBlob: vi.fn(),
}))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { createChannel, fetchChannelOrderCodes, fetchChannelOrders, fetchChannels, generateCodes, importRoster, payConfirmChannelOrder, updateChannel, createChannelOrder } from '../../api/channel'
import { fetchPriceRules, fetchProducts, type PriceRule } from '../../api/product'
import { saveBlob } from '../../utils/download'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import ChannelsView from '../ChannelsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedChannels = vi.mocked(fetchChannels)
const mockedCreateChannel = vi.mocked(createChannel)
const mockedUpdateChannel = vi.mocked(updateChannel)
const mockedCreateOrder = vi.mocked(createChannelOrder)
const mockedPayConfirm = vi.mocked(payConfirmChannelOrder)
const mockedGenerateCodes = vi.mocked(generateCodes)
const mockedCodes = vi.mocked(fetchChannelOrderCodes)
const mockedImport = vi.mocked(importRoster)
const mockedOrders = vi.mocked(fetchChannelOrders)
const mockedProducts = vi.mocked(fetchProducts)
const mockedRules = vi.mocked(fetchPriceRules)
const mockedSaveBlob = vi.mocked(saveBlob)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const channels = [{ id: 2, channelName: '阳泉市总工会', unitType: 1, contactName: '李*', contactMobileMask: '138****5678', inviteCode: 'YQGH001', entryUrl: 'https://card.xxx.com/gh/YQGH001', status: 1, orderCount: 2 }]
const orders = [
  { id: 5, orderNo: 'GH20261126001', channelId: 2, source: 1, cardQty: 20000, unitPrice: '88.00', totalAmount: '1760000.00', payStatus: 1, deliverMode: 1, status: 2, generatedCount: 0 },
  { id: 6, orderNo: 'GH20261127002', channelId: 2, source: 2, cardQty: 3000, unitPrice: '93.00', totalAmount: '279000.00', payStatus: 0, deliverMode: 2, status: 1 },
]
const priceRules = [
  { id: 1, productId: 1, channelType: 1, price: '93.00', minQty: 1, maxQty: 9999, status: 1 },
  { id: 2, productId: 1, channelType: 1, price: '88.00', minQty: 10000, maxQty: 200000, status: 1 },
  { id: 3, productId: 1, channelType: 2, price: '98.00', minQty: 1, maxQty: 999999, status: 1 },
]

type VM = {
  loadOrders: () => Promise<void>
  openCreateChannel: () => void
  saveChannel: () => Promise<void>
  toggleChannel: (c: { id: number; channelName: string; status?: number }) => Promise<void>
  copyEntry: (url: string) => Promise<void>
  downloadEntryQr: (c: { channelName: string; entryUrl?: string }) => Promise<void>
  openCreateOrder: () => Promise<void>
  submitOrder: () => Promise<void>
  openPayConfirm: (o: { id: number; orderNo: string; totalAmount?: string }) => void
  submitPayConfirm: () => Promise<void>
  openGenerateCodes: (o: { id: number; orderNo: string; cardQty: number; generatedCount?: number }) => void
  submitGenerateCodes: () => Promise<void>
  openImport: (o: { id: number; orderNo: string }) => void
  onImportFile: (f: File) => Promise<boolean>
  openProgress: (o: { id: number; orderNo: string }) => Promise<void>
  orderForm: Record<string, any>
  channelForm: Record<string, any>
  previewPrice: string
  previewTotal: string
  matchRule: (rules: Array<Partial<PriceRule>>, qty: number) => { price: string } | null
}

describe('ChannelsView（B10 工会管理）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedChannels.mockReset().mockResolvedValue({ list: channels, total: 1, pageNo: 1, pageSize: 20 })
    mockedCreateChannel.mockReset().mockResolvedValue({ id: 3, inviteCode: 'YQGH002', entryUrl: 'https://card.xxx.com/gh/YQGH002' })
    mockedUpdateChannel.mockReset().mockResolvedValue(true)
    mockedCreateOrder.mockReset().mockResolvedValue({ orderNo: 'GH20261127003', unitPrice: '88.00', totalAmount: '1760000.00', status: 1 })
    mockedPayConfirm.mockReset().mockResolvedValue(true)
    mockedGenerateCodes.mockReset().mockResolvedValue({ generated: 20000, batchNo: 'B001' })
    mockedCodes.mockReset().mockResolvedValue({ list: [{ id: 1, codeMask: 'K7****3BFD', status: 0, usedTime: null, invalidReason: null }], total: 1, pageNo: 1, pageSize: 20 })
    mockedImport.mockReset().mockResolvedValue({ total: 500, success: 487, failed: 13, errors: [{ row: 12, reason: '身份证号校验位错误', value: '1403…12X' }], errorFileUrl: 'https://…/err.xlsx' })
    mockedOrders.mockReset().mockResolvedValue({ list: orders, total: 2, pageNo: 1, pageSize: 20 })
    mockedProducts.mockReset().mockResolvedValue({ list: [{ id: 1, productName: '年卡' }], total: 1, pageNo: 1, pageSize: 100 })
    mockedRules.mockReset().mockResolvedValue(priceRules)
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('单位列表 + 新增单位后展示入口链接与邀请码', async () => {
    const wrapper = mountPage(ChannelsView, { routerMock: createRouterMock({ path: '/channels' }) })
    await flush()
    const text = wrapper.text()
    expect(text).toContain('阳泉市总工会')
    expect(text).toContain('138****5678')
    expect(text).toContain('YQGH001')
    expect(text).toContain('工会')
    const vm = wrapper.vm as unknown as VM
    vm.openCreateChannel()
    await vm.saveChannel()
    expect(mockedCreateChannel).not.toHaveBeenCalled()
    Object.assign(vm.channelForm, { channelName: '高新区工会', contactName: '赵*', contactMobile: '13800001111', unitType: 1 })
    await vm.saveChannel()
    await flush()
    expect(mockedCreateChannel).toHaveBeenCalledWith({ channelName: '高新区工会', contactName: '赵*', contactMobile: '13800001111', unitType: 1, remark: '' })
    expect(wrapper.text()).toContain('YQGH002')
    expect(wrapper.text()).toContain('https://card.xxx.com/gh/YQGH002')
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: vi.fn().mockResolvedValue(undefined) }, configurable: true })
    await vm.copyEntry('https://card.xxx.com/gh/YQGH002')
    expect(mockedSuccess).toHaveBeenCalledWith('已复制')
  })

  it('1001 手机号已建档 → 展示后端原因；停用二次确认', async () => {
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreateChannel()
    Object.assign(vm.channelForm, { channelName: 'x', contactName: 'y', contactMobile: '13800002222' })
    mockedCreateChannel.mockRejectedValueOnce(new ApiError(1001, '手机号已建档'))
    await vm.saveChannel()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '这个手机号已经建过档')
    await vm.toggleChannel(channels[0])
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('停用'), '单位启停', expect.anything())
    expect(mockedUpdateChannel).toHaveBeenCalledWith(2, expect.objectContaining({ status: 0 }))
  })

  it('代下单：卡量校验、阶梯价预览（≥1 万张取低价）、提交体 #88', async () => {
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.openCreateOrder()
    await flush()
    expect(vm.previewPrice).toBe('93.00')
    expect(vm.previewTotal).toBe('93000.00')
    Object.assign(vm.orderForm, { channelId: 2, productId: 1, cardQty: 20000, deliverMode: 1, contractFileUrl: '/files/c.pdf', remark: '合同号 HT001' })
    expect(vm.previewPrice).toBe('88.00')
    expect(vm.previewTotal).toBe('1760000.00')
    await vm.submitOrder()
    expect(mockedCreateOrder).toHaveBeenCalledWith({ channelId: 2, productId: 1, cardQty: 20000, deliverMode: 1, contractFileUrl: '/files/c.pdf', remark: '合同号 HT001', requestId: expect.stringMatching(/^[0-9a-f-]{36}$/) })
    expect(mockedSuccess).toHaveBeenCalledWith(expect.stringContaining('GH20261127003'))
    Object.assign(vm.orderForm, { cardQty: 0 })
    mockedCreateOrder.mockClear()
    await vm.submitOrder()
    expect(mockedCreateOrder).not.toHaveBeenCalled()
    // 没有区间信息时：≥1 万张取低价，不足取高价
    expect(vm.matchRule([{ id: 1, productId: 1, channelType: 1, price: '88.00' }, { id: 2, productId: 1, channelType: 1, price: '93.00' }], 5000)?.price).toBe('93.00')
    expect(vm.matchRule([{ id: 1, productId: 1, channelType: 1, price: '88.00' }, { id: 2, productId: 1, channelType: 1, price: '93.00' }], 20000)?.price).toBe('88.00')
  })

  it('收款确认（#89）/ 生成兑换码（#90，数量默认 = 卡量 − 已生成）/ 查看进度（#91 掩码）', async () => {
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openPayConfirm(orders[1])
    await vm.submitPayConfirm()
    expect(mockedPayConfirm).toHaveBeenCalledWith(6, { payTime: expect.stringMatching(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/), payAmount: '279000.00' })
    expect(mockedSuccess).toHaveBeenCalledWith(expect.stringContaining('执行中'))

    vm.openGenerateCodes(orders[0])
    await vm.submitGenerateCodes()
    expect(mockedGenerateCodes).toHaveBeenCalledWith(5, { qty: 20000, redeemExpireDate: expect.stringMatching(/^\d{4}-03-31$/), requestId: expect.any(String) })
    expect(mockedSuccess).toHaveBeenCalledWith(expect.stringContaining('20,000'))

    await vm.openProgress(orders[0])
    await flush()
    expect(mockedCodes).toHaveBeenCalledWith(5, { status: '', keyword: '', pageNo: 1, pageSize: 20 })
    expect(wrapper.text()).toContain('K7****3BFD')
  })

  it('名单导入（#92）：类型 / 大小校验；结果 total / success / failed / errors 渲染', async () => {
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openImport(orders[1])
    await flush()
    expect(await vm.onImportFile(new File(['x'], 'a.txt', { type: 'text/plain' }))).toBe(false)
    expect(mockedImport).not.toHaveBeenCalled()
    expect(await vm.onImportFile(new File(['x'.repeat(5 * 1024 * 1024 + 1)], 'big.xlsx'))).toBe(false)
    expect(mockedImport).not.toHaveBeenCalled()
    await vm.onImportFile(new File(['x'], 'roster.xlsx'))
    await flush()
    expect(mockedImport).toHaveBeenCalledWith(6, expect.any(File))
    const text = wrapper.text()
    expect(text).toContain('487')
    expect(text).toContain('13')
    expect(text).toContain('身份证号校验位错误')
    expect(text).toContain('下载错误行')
  })

  it('团购单列表 404 → 显示「暂时拿不到」', async () => {
    mockedOrders.mockRejectedValueOnce(new ApiError(404, '接口不存在'))
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.loadOrders()
    await flush()
    expect(wrapper.text()).toContain('团购单列表暂时拿不到')
  })

  it('下载二维码：把入口链接编成模块矩阵、画到 canvas（边距 4 模块 × 8px）、导出 PNG 并触发下载', async () => {
    // jsdom 的 canvas 没有 2d 上下文和 toBlob：记下画布尺寸和 fillRect 调用
    const fillRect = vi.fn()
    const canvases: Array<{ width: number; height: number }> = []
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockImplementation(function (this: HTMLCanvasElement) {
      canvases.push({ width: this.width, height: this.height })
      return { fillRect, fillStyle: '' } as unknown as CanvasRenderingContext2D
    })
    const proto = HTMLCanvasElement.prototype as unknown as Record<string, unknown>
    if (typeof proto.toBlob !== 'function') proto.toBlob = () => {}
    const toBlob = vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(function (this: HTMLCanvasElement, cb) {
      cb(new Blob(['png'], { type: 'image/png' }))
    })
    const wrapper = mountPage(ChannelsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(wrapper.findAll('button').filter((b) => b.text() === '下载二维码').length).toBeGreaterThanOrEqual(1)
    await vm.downloadEntryQr(channels[0])
    await flush()
    // https://card.xxx.com/gh/YQGH001 → 版本 3，边长 29；(29 + 4 × 2) × 8 = 296px
    expect(canvases[0]).toEqual({ width: 296, height: 296 })
    // 第一笔是整张浅色底，之后每个深色模块一笔
    expect(fillRect).toHaveBeenCalledWith(0, 0, 296, 296)
    expect(fillRect.mock.calls.length).toBeGreaterThan(100)
    expect(toBlob).toHaveBeenCalledTimes(1)
    expect(toBlob.mock.calls[0][1]).toBe('image/png')
    expect(mockedSaveBlob).toHaveBeenCalledTimes(1)
    expect(mockedSaveBlob.mock.calls[0][0]).toBeInstanceOf(Blob)
    expect(mockedSaveBlob.mock.calls[0][1]).toBe('工会入口-阳泉市总工会.png')
    expect(mockedSuccess).toHaveBeenCalledWith('二维码已下载')
    // 没有入口链接的单位不生成
    mockedSaveBlob.mockClear()
    await vm.downloadEntryQr({ channelName: 'x', entryUrl: '' })
    expect(mockedSaveBlob).not.toHaveBeenCalled()
    toBlob.mockRestore()
  })
})
