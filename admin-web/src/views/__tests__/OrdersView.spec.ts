import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', () => ({ fetchOrders: vi.fn(), fetchOrderDetail: vi.fn(), offlinePay: vi.fn(), manualOpen: vi.fn() }))
vi.mock('../../api/refund', () => ({ fetchRefunds: vi.fn(), acceptRefund: vi.fn(), approveRefund: vi.fn(), rejectRefund: vi.fn() }))
vi.mock('../../api/upload', () => ({ uploadFile: vi.fn(), UPLOAD_TIMEOUT: 60000 }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { fetchOrderDetail, fetchOrders, manualOpen, offlinePay } from '../../api/order'
import { acceptRefund, approveRefund, fetchRefunds, rejectRefund } from '../../api/refund'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import OrdersView from '../OrdersView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedOrders = vi.mocked(fetchOrders)
const mockedDetail = vi.mocked(fetchOrderDetail)
const mockedOfflinePay = vi.mocked(offlinePay)
const mockedManualOpen = vi.mocked(manualOpen)
const mockedRefunds = vi.mocked(fetchRefunds)
const mockedAccept = vi.mocked(acceptRefund)
const mockedApprove = vi.mocked(approveRefund)
const mockedReject = vi.mocked(rejectRefund)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

/** #56 列表项的真实字段：cardQty / payChannel / orderStatus / bizType */
const orderRows = [
  { orderNo: 'DD2026112600031', channelType: 2, channelName: '市民', bizType: 1, bizName: '购卡', cardQty: 1, payAmount: '98.00', payChannel: 'mock', orderStatus: 1, orderStatusName: '已支付', cardStatus: 0, cardStatusName: '待实名', createTime: '2026-11-26 10:02:00' },
  { orderNo: 'GH20261126001', channelType: 1, channelName: '工会', bizType: 1, bizName: '购卡', cardQty: 20000, payAmount: '1760000.00', payChannel: null, orderStatus: 0, orderStatusName: '待支付', cardStatus: null, createTime: '2026-11-26 09:00:00' },
  { orderNo: 'DD2026112600007', channelType: 2, channelName: '市民', bizType: 2, bizName: '续费', cardQty: 1, payAmount: '98.00', payChannel: 'mock', orderStatus: 1, orderStatusName: '已支付', cardStatus: 1, cardStatusName: '有效', createTime: '2026-11-26 08:00:00' },
]
const refundRows = [
  { id: 11, orderNo: 'DD2026112600031', holderMask: '张*', idCardTail: '1234', refundType: 4, refundStatus: 1, refundAmount: '98.00', applyTime: '2026-11-26 10:02:00' },
  { id: 12, orderNo: 'DD2026112500029', holderMask: '王*', idCardTail: '4407', refundType: 3, refundStatus: 2, refundAmount: '49.00', applyTime: '2026-11-26 09:40:00' },
]
/** #57 详情的真实字段：退款 / 发票平铺，日志是 operatorName / summary */
const detailBase = {
  orderNo: 'DD2026112600031',
  createTime: '2026-11-26 10:02:00',
  channelType: 2,
  channelName: '市民',
  bizType: 1,
  bizName: '购卡',
  cardQty: 1,
  payAmount: '98.00',
  payChannel: 'mock',
  payTime: '2026-11-26 10:02:10',
  orderStatus: 1,
  orderStatusName: '已支付',
  cardStatus: 0,
  cardStatusName: '待实名',
  refundType: null,
  refundStatus: 0,
  invoiceTitle: null,
  cards: [{ cardNoTail: '1234', status: 0, statusName: '待实名', expireDate: '2027-11-09' }],
  logs: [{ time: '2026-11-26 10:02:10', operatorName: '系统', action: 'paid', summary: '支付成功' }],
}

type VM = {
  filters: Record<string, unknown>
  activeTab: string
  todoOnly: boolean
  clearTodo: () => void
  loadOrders: () => Promise<void>
  loadRefunds: () => Promise<void>
  openDetail: (r: { orderNo: string }) => Promise<void>
  openOfflinePay: (r: { orderNo: string; payAmount?: string }) => void
  submitOfflinePay: () => Promise<void>
  onManualOpen: (r: { orderNo: string }) => Promise<void>
  openRefund: (r: { id: number; orderNo: string }, a: 'accept' | 'approve' | 'reject') => void
  submitRefund: () => Promise<void>
  actionsOf: (r: { refundStatus?: number }) => string[]
  canOfflinePay: (r: Record<string, unknown>) => boolean
  canManualOpen: (r: Record<string, unknown>) => boolean
  payForm: Record<string, unknown>
  refundForm: Record<string, unknown>
}

function mount(role: 'OPERATOR' | 'FINANCE', query: Record<string, string> = {}) {
  saveAdminSession({ token: 't', roleCode: role })
  return mountPage(OrdersView, { routerMock: createRouterMock({ path: '/orders', query }) })
}

describe('OrdersView（B3 订单管理 + 退款审核）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedOrders.mockReset().mockResolvedValue({ list: orderRows as never, total: 3, pageNo: 1, pageSize: 20 })
    mockedRefunds.mockReset().mockResolvedValue({ list: refundRows, total: 2, pageNo: 1, pageSize: 20 })
    mockedDetail.mockReset().mockResolvedValue(detailBase)
    mockedOfflinePay.mockReset().mockResolvedValue(true)
    mockedManualOpen.mockReset().mockResolvedValue({ cardsCreated: 2 })
    mockedAccept.mockReset().mockResolvedValue(true)
    mockedApprove.mockReset().mockResolvedValue(true)
    mockedReject.mockReset().mockResolvedValue(true)
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('列表读 cardQty / payChannel / orderStatus；筛选参数透传；行操作按状态给', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(mockedOrders.mock.calls[0][0]).toMatchObject({ pageNo: 1, pageSize: 20 })
    const text = wrapper.text()
    expect(text).toContain('DD2026112600031')
    expect(text).toContain('¥98.00')
    expect(text).toContain('微信支付')
    expect(text).toContain('待实名')
    expect(text).toContain('¥1,760,000.00')
    // 待支付的购卡单：登记收款；已支付的购卡单：手工开卡；续费单：只看详情
    expect(vm.canOfflinePay(orderRows[1])).toBe(true)
    expect(vm.canOfflinePay(orderRows[0])).toBe(false)
    expect(vm.canManualOpen(orderRows[0])).toBe(true)
    expect(vm.canManualOpen(orderRows[2])).toBe(false)
    expect(vm.canManualOpen(orderRows[1])).toBe(false)
    // 普通筛选
    Object.assign(vm.filters, { orderNo: 'DD1', mobileTail: '5678', channelType: 1, cardStatus: 1, payType: 'mock' })
    await vm.loadOrders()
    expect(mockedOrders.mock.calls.at(-1)?.[0]).toMatchObject({ orderNo: 'DD1', mobileTail: '5678', channelType: 1, cardStatus: 1, payType: 'mock' })
  })

  it('工作台待办 todo=paid-not-opened：接口带 unopened=true 只看已支付未开卡，关掉即恢复', async () => {
    const wrapper = mount('OPERATOR', { todo: 'paid-not-opened' })
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.todoOnly).toBe(true)
    expect(mockedOrders.mock.calls[0][0]).toMatchObject({ unopened: true })
    expect(wrapper.text()).toContain('只看已支付未开卡的订单')
    // 哪些单算「未开卡」由接口筛（这里是 mock，返回什么就显示什么）；已支付的购卡单照常给「手工开卡」
    expect(wrapper.text()).toContain('手工开卡')
    vm.clearTodo()
    await flush()
    expect(vm.todoOnly).toBe(false)
    expect(mockedOrders.mock.calls.at(-1)?.[0].unopened).toBeUndefined()
    expect(wrapper.text()).toContain('登记收款')
  })

  it('财务看不到登记收款 / 手工开卡按钮；运营能', async () => {
    const fin = mount('FINANCE')
    await flush()
    expect(fin.text()).not.toContain('登记收款')
    expect(fin.text()).not.toContain('手工开卡')
    cleanUp()
    const ops = mount('OPERATOR')
    await flush()
    expect(ops.text()).toContain('登记收款')
    expect(ops.text()).toContain('手工开卡')
  })

  it('详情抽屉：订单 / 卡 / 退款 / 发票 / 日志都按真实字段读', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.openDetail(orderRows[0])
    await flush()
    expect(mockedDetail).toHaveBeenCalledWith('DD2026112600031')
    const text = wrapper.text()
    expect(text).toContain('订单详情')
    expect(text).toContain('1234')
    expect(text).toContain('2027-11-09')
    expect(text).toContain('操作日志')
    expect(text).toContain('支付成功')
    // 没有退款 / 发票时不显示这两块
    expect(wrapper.findAll('.section-title').map((s) => s.text())).not.toContain('退款')
    expect(wrapper.findAll('.section-title').map((s) => s.text())).not.toContain('发票')

    mockedDetail.mockResolvedValueOnce({
      ...detailBase,
      refundType: 3,
      refundTypeName: '学生证驳回后选退款',
      refundStatus: 1,
      refundStatusName: '客服受理中',
      refundAmount: '98.00',
      refundApplyTime: '2026-11-26 11:00:00',
      refundReason: '重复支付',
      invoiceType: 2,
      invoiceTitle: '阳泉某公司',
      invoiceTaxNo: '91140000MA0XXXXX',
    } as never)
    await vm.openDetail(orderRows[0])
    await flush()
    const text2 = wrapper.text()
    expect(text2).toContain('退款')
    expect(text2).toContain('重复支付')
    expect(text2).toContain('发票')
    expect(text2).toContain('阳泉某公司')
  })

  it('登记线下收款：金额必填；上传回单拿 URL 后随 #58 提交', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openOfflinePay(orderRows[1])
    await flush()
    Object.assign(vm.payForm, { payAmount: '', payTime: '2026-11-26 10:00:00' })
    await vm.submitOfflinePay()
    expect(mockedOfflinePay).not.toHaveBeenCalled()
    Object.assign(vm.payForm, { payAmount: '1760000.00', voucherUrl: '/files/v.png', remark: '对公' })
    await vm.submitOfflinePay()
    expect(mockedOfflinePay).toHaveBeenCalledWith('GH20261126001', { payTime: '2026-11-26 10:00:00', payAmount: '1760000.00', voucherUrl: '/files/v.png', remark: '对公' })
    expect(mockedSuccess).toHaveBeenCalledWith('收款已登记')
  })

  it('手工开卡：二次确认 → #59 → 「已开卡 N 张」', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onManualOpen(orderRows[0])
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedManualOpen).toHaveBeenCalledWith('DD2026112600031')
    expect(mockedSuccess).toHaveBeenCalledWith('已开卡 2 张')
    mockedManualOpen.mockResolvedValueOnce({ cardsCreated: 0 })
    mockedSuccess.mockClear()
    await vm.onManualOpen(orderRows[0])
    expect(mockedSuccess).toHaveBeenCalledWith('没有需要开的卡')
  })

  it('退款审核：按角色显示按钮（运营：受理通过 / 驳回；财务：审核并发起退款 / 驳回）', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.activeTab = 'refunds'
    await vm.loadRefunds()
    await flush()
    expect(mockedRefunds).toHaveBeenCalledWith({ refundStatus: '', pageNo: 1, pageSize: 20 })
    expect(vm.actionsOf(refundRows[0])).toEqual(['accept', 'reject'])
    expect(vm.actionsOf(refundRows[1])).toEqual(['reject'])
    cleanUp()
    const fin = mount('FINANCE')
    await flush()
    const fvm = fin.vm as unknown as VM
    expect(fvm.actionsOf(refundRows[0])).toEqual(['reject'])
    expect(fvm.actionsOf(refundRows[1])).toEqual(['approve', 'reject'])
  })

  it('受理通过 remark 必填 → #61；驳回 reason 必填 → #63；审核并发起退款二次确认 → #62', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openRefund(refundRows[0], 'accept')
    await flush()
    await vm.submitRefund()
    expect(mockedAccept).not.toHaveBeenCalled()
    Object.assign(vm.refundForm, { remark: '重复支付，同意进入财务审核' })
    await vm.submitRefund()
    expect(mockedAccept).toHaveBeenCalledWith(11, '重复支付，同意进入财务审核')

    vm.openRefund(refundRows[0], 'reject')
    await vm.submitRefund()
    expect(mockedReject).not.toHaveBeenCalled()
    Object.assign(vm.refundForm, { reason: '不符合退款条件' })
    await vm.submitRefund()
    expect(mockedReject).toHaveBeenCalledWith(11, '不符合退款条件')

    vm.openRefund(refundRows[1], 'approve')
    mockedConfirm.mockResolvedValueOnce(false)
    await vm.submitRefund()
    expect(mockedApprove).not.toHaveBeenCalled()
    await vm.submitRefund()
    expect(mockedApprove).toHaveBeenCalledWith(12)
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('原路退款'), '审核并发起退款', expect.anything())
  })

  it('5003 退款调用失败：提示仍是待打款', async () => {
    const { ApiError } = await import('../../api/http')
    mockedApprove.mockRejectedValueOnce(new ApiError(5003, '支付或退款调用失败'))
    const fin = mount('FINANCE')
    await flush()
    const vm = fin.vm as unknown as VM
    vm.openRefund(refundRows[1], 'approve')
    await vm.submitRefund()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), expect.stringContaining('待打款'))
  })
})
