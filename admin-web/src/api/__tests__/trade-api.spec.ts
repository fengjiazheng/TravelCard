import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { get, post, put } from '../http'
import { fetchMe, login } from '../auth'
import { fetchDashboard } from '../dashboard'
import { createProduct, fetchPriceRules, fetchProducts, savePriceRule, updateProduct } from '../product'
import { fetchOrderDetail, fetchOrders, manualOpen, offlinePay } from '../order'
import { acceptRefund, approveRefund, fetchRefunds, rejectRefund } from '../refund'
import { cardAction, fetchCards } from '../card'
import { batchVerifyHolders, fetchHoldersVerify } from '../holder'
import { fetchAdminUsers, saveAdminUser } from '../adminUser'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)
const mockedPut = vi.mocked(put)

beforeEach(() => {
  mockedGet.mockReset().mockResolvedValue({})
  mockedPost.mockReset().mockResolvedValue({})
  mockedPut.mockReset().mockResolvedValue({})
})

describe('api/auth', () => {
  it('login / fetchMe', async () => {
    await login('ops01', 'yqcard123')
    expect(mockedPost).toHaveBeenCalledWith('/admin/auth/login', { account: 'ops01', password: 'yqcard123' })
    await fetchMe()
    expect(mockedGet).toHaveBeenCalledWith('/admin/auth/me')
  })
})

describe('api/dashboard', () => {
  it('fetchDashboard 带 month；不传则不带', async () => {
    await fetchDashboard('2026-11')
    expect(mockedGet).toHaveBeenCalledWith('/admin/dashboard', { month: '2026-11' })
    mockedGet.mockClear()
    await fetchDashboard()
    expect(mockedGet.mock.calls[0][0]).toBe('/admin/dashboard')
    expect(mockedGet.mock.calls[0][1]).toBeUndefined()
  })
})

describe('api/product', () => {
  it('fetchProducts：status 为空时不传', async () => {
    await fetchProducts({ pageNo: 1, pageSize: 20, status: '' })
    expect(mockedGet).toHaveBeenCalledWith('/admin/products', { pageNo: 1, pageSize: 20 })
    mockedGet.mockClear()
    await fetchProducts({ pageNo: 1, pageSize: 20, status: 1 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/products', { pageNo: 1, pageSize: 20, status: 1 })
  })
  it('createProduct → POST；updateProduct → PUT /admin/products/{id}', async () => {
    await createProduct({ productName: '年卡', validDays: 365 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/products', { productName: '年卡', validDays: 365 })
    await updateProduct(3, { productName: '年卡', status: 0 })
    expect(mockedPut).toHaveBeenCalledWith('/admin/products/3', { productName: '年卡', status: 0 })
  })
  it('fetchPriceRules / savePriceRule（学生卡限量带 superPassword）', async () => {
    await fetchPriceRules(1)
    expect(mockedGet).toHaveBeenCalledWith('/admin/price-rules', { productId: 1 })
    await savePriceRule({ id: 4, productId: 1, channelType: 3, price: '49.00', stockLimit: 3000, superPassword: 'pw' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/price-rules', { id: 4, productId: 1, channelType: 3, price: '49.00', stockLimit: 3000, superPassword: 'pw' })
  })
})

describe('api/order', () => {
  it('fetchOrders 只传有值的筛选（unopened=false 和空值都不传）', async () => {
    await fetchOrders({ pageNo: 2, pageSize: 20, orderNo: 'DD1', mobileTail: '', channelType: '', cardStatus: 1, payType: 'wechat', startTime: '2026-11-01 00:00:00', endTime: '2026-11-30 23:59:59', unopened: true })
    expect(mockedGet).toHaveBeenCalledWith('/admin/orders', { pageNo: 2, pageSize: 20, orderNo: 'DD1', cardStatus: 1, payType: 'wechat', startTime: '2026-11-01 00:00:00', endTime: '2026-11-30 23:59:59', unopened: true })
    await fetchOrders({ pageNo: 1, pageSize: 20, unopened: false })
    expect(mockedGet).toHaveBeenLastCalledWith('/admin/orders', { pageNo: 1, pageSize: 20 })
  })
  it('fetchOrderDetail / offlinePay / manualOpen', async () => {
    await fetchOrderDetail('DD1')
    expect(mockedGet).toHaveBeenCalledWith('/admin/orders/DD1')
    await offlinePay('DD1', { payTime: '2026-11-26 10:00:00', payAmount: '1760000.00', voucherUrl: '/files/v.png', remark: 'r' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/orders/DD1/offline-pay', { payTime: '2026-11-26 10:00:00', payAmount: '1760000.00', voucherUrl: '/files/v.png', remark: 'r' })
    await manualOpen('DD1')
    expect(mockedPost).toHaveBeenCalledWith('/admin/orders/DD1/manual-open')
  })
})

describe('api/refund', () => {
  it('fetchRefunds / accept / approve / reject', async () => {
    await fetchRefunds({ refundStatus: 1, pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/refunds', { pageNo: 1, pageSize: 20, refundStatus: 1 })
    await acceptRefund(9, '同意进入财务审核')
    expect(mockedPost).toHaveBeenCalledWith('/admin/refunds/9/accept', { remark: '同意进入财务审核' })
    await approveRefund(9)
    expect(mockedPost).toHaveBeenCalledWith('/admin/refunds/9/approve')
    await rejectRefund(9, '不符合退款条件')
    expect(mockedPost).toHaveBeenCalledWith('/admin/refunds/9/reject', { reason: '不符合退款条件' })
  })
})

describe('api/card', () => {
  it('fetchCards 筛选参数', async () => {
    await fetchCards({ pageNo: 1, pageSize: 20, cardNo: '1234', status: 1, startDateFrom: '2026-11-01 00:00:00', startDateTo: '2026-11-30 23:59:59' })
    expect(mockedGet).toHaveBeenCalledWith('/admin/cards', { pageNo: 1, pageSize: 20, cardNo: '1234', status: 1, startDateFrom: '2026-11-01 00:00:00', startDateTo: '2026-11-30 23:59:59' })
  })
  it('cardAction：action / days / reason / newHolder / version', async () => {
    await cardAction(12, { action: 'freeze', reason: '投诉', version: 0 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/cards/12/action', { action: 'freeze', reason: '投诉', version: 0 })
    await cardAction(12, { action: 'rebind', reason: '', newHolder: { realName: '张三', idCardNo: '11010519491231002X', mobile: '13800005678' }, version: 3 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/cards/12/action', { action: 'rebind', reason: '', newHolder: { realName: '张三', idCardNo: '11010519491231002X', mobile: '13800005678' }, version: 3 })
  })
})

describe('api/holder', () => {
  it('fetchHoldersVerify / batchVerifyHolders', async () => {
    await fetchHoldersVerify({ verifyStatus: 0, pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/holders/verify', { pageNo: 1, pageSize: 20, verifyStatus: 0 })
    await batchVerifyHolders({ holderIds: [1, 2], action: 'pass' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/holders/verify/batch', { holderIds: [1, 2], action: 'pass' })
    await batchVerifyHolders({ holderIds: [3], action: 'reject', reason: '模糊不清' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/holders/verify/batch', { holderIds: [3], action: 'reject', reason: '模糊不清' })
  })
})

describe('api/adminUser', () => {
  it('fetchAdminUsers / saveAdminUser', async () => {
    await fetchAdminUsers({ pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/users', { pageNo: 1, pageSize: 20 })
    await saveAdminUser({ id: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR', status: 0 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/users', { id: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR', status: 0 })
  })
})
