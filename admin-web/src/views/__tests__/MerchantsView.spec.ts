import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/merchant', () => ({ fetchMerchants: vi.fn(), createMerchant: vi.fn(), updateMerchant: vi.fn() }))
vi.mock('../../api/benefit', () => ({ fetchBenefits: vi.fn(), saveBenefit: vi.fn() }))
vi.mock('../../api/product', () => ({ fetchProducts: vi.fn(), fetchPriceRules: vi.fn(), createProduct: vi.fn(), updateProduct: vi.fn(), savePriceRule: vi.fn() }))
vi.mock('../../api/upload', () => ({ uploadFile: vi.fn(), UPLOAD_TIMEOUT: 60000 }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { fetchBenefits, saveBenefit } from '../../api/benefit'
import { createMerchant, fetchMerchants, updateMerchant } from '../../api/merchant'
import { fetchProducts } from '../../api/product'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import MerchantsView from '../MerchantsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedMerchants = vi.mocked(fetchMerchants)
const mockedCreateMerchant = vi.mocked(createMerchant)
const mockedUpdateMerchant = vi.mocked(updateMerchant)
const mockedBenefits = vi.mocked(fetchBenefits)
const mockedSaveBenefit = vi.mocked(saveBenefit)
const mockedProducts = vi.mocked(fetchProducts)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const merchants = [
  { id: 1, merchantName: '娘子关景区', merchantType: 1, tier: 'A', regionName: '平定县', openTime: '08:30-17:30', phone: '0353-1234567', status: 1 },
  { id: 2, merchantName: '藏山景区', merchantType: 1, tier: 'A', status: 1 },
]
const benefits = [
  { id: 9, merchantId: 1, merchantName: '娘子关景区', productId: 1, productName: '年卡', benefitType: 1, limitPerDay: 1, excludeDates: '["2026-10-01~2026-10-07"]', settlePrice: '25.00', validFrom: '2026-01-01', validTo: '2026-12-31', status: 1 },
]

type VM = {
  loadMerchants: () => Promise<void>
  loadBenefits: () => Promise<void>
  openCreateMerchant: () => void
  openEditMerchant: (m: { id: number }) => void
  saveMerchant: () => Promise<void>
  openCreateBenefit: () => void
  openEditBenefit: (b: { id: number }) => void
  saveBenefitRule: () => Promise<void>
  priceChanged: boolean
  benefitForm: Record<string, any>
  merchantForm: Record<string, any>
}

describe('MerchantsView（B6 商户与权益）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedMerchants.mockReset().mockResolvedValue({ list: merchants, total: 2, pageNo: 1, pageSize: 20 })
    mockedCreateMerchant.mockReset().mockResolvedValue({ id: 3 })
    mockedUpdateMerchant.mockReset().mockResolvedValue(true)
    mockedBenefits.mockReset().mockResolvedValue(benefits)
    mockedSaveBenefit.mockReset().mockResolvedValue(true)
    mockedProducts.mockReset().mockResolvedValue({ list: [{ id: 1, productName: '年卡' }], total: 1, pageNo: 1, pageSize: 100 })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('商户与权益列表渲染（excludeDates 兼容 JSON 字符串）；说明类小字已删除', async () => {
    const wrapper = mountPage(MerchantsView, { routerMock: createRouterMock({ path: '/merchants' }) })
    await flush()
    const text = wrapper.text()
    expect(text).not.toContain('核销只记次数')
    expect(text).toContain('娘子关景区')
    expect(text).toContain('08:30-17:30')
    expect(text).toContain('¥25.00')
    expect(text).toContain('2026-10-01~2026-10-07')
    expect(text).toContain('免首道门票')
  })

  it('新增商户（#69）；编辑商户二次确认后 PUT（#70）；1001 名称重复展示 msg', async () => {
    const wrapper = mountPage(MerchantsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreateMerchant()
    await vm.saveMerchant()
    expect(mockedCreateMerchant).not.toHaveBeenCalled()
    Object.assign(vm.merchantForm, { merchantName: '冠山景区', tier: 'B', coverImgs: '/files/a.png,/files/b.png' })
    mockedCreateMerchant.mockRejectedValueOnce(new ApiError(1001, '商户名称重复'))
    await vm.saveMerchant()
    expect(mockedCreateMerchant).toHaveBeenCalledWith(expect.objectContaining({ merchantName: '冠山景区', tier: 'B', coverImgs: ['/files/a.png', '/files/b.png'] }))
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '保存失败')
    vm.openEditMerchant(merchants[0])
    Object.assign(vm.merchantForm, { intro: '更新简介' })
    await vm.saveMerchant()
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedUpdateMerchant).toHaveBeenCalledWith(1, expect.objectContaining({ merchantName: '娘子关景区', intro: '更新简介' }))
  })

  it('编辑权益时改了 settlePrice 而未填变更单号 / 生效日期 → 前端拦截；填了才提交（#72）', async () => {
    const wrapper = mountPage(MerchantsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openEditBenefit(benefits[0])
    expect(vm.priceChanged).toBe(false)
    Object.assign(vm.benefitForm, { settlePrice: '28.00' })
    expect(vm.priceChanged).toBe(true)
    await vm.saveBenefitRule()
    expect(mockedSaveBenefit).not.toHaveBeenCalled()
    Object.assign(vm.benefitForm, { changeOrderNo: 'BG20261101', changeEffectiveDate: '2026-12-01' })
    await vm.saveBenefitRule()
    expect(mockedSaveBenefit).toHaveBeenCalledWith(expect.objectContaining({ id: 9, settlePrice: '28.00', changeOrderNo: 'BG20261101', changeEffectiveDate: '2026-12-01', excludeDates: ['2026-10-01~2026-10-07'] }))
    expect(mockedSuccess).toHaveBeenCalledWith('权益已更新')
  })

  it('没改单价时不带变更单号；1001 展示后端原因', async () => {
    const wrapper = mountPage(MerchantsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openEditBenefit(benefits[0])
    Object.assign(vm.benefitForm, { benefitDesc: '免首道门票' })
    await vm.saveBenefitRule()
    const body = mockedSaveBenefit.mock.calls[0][0] as Record<string, unknown>
    expect(body.changeOrderNo).toBeUndefined()
    expect(body.changeEffectiveDate).toBeUndefined()
    vm.openCreateBenefit()
    Object.assign(vm.benefitForm, { merchantId: 1, productId: 1, settlePrice: '25.00' })
    mockedSaveBenefit.mockRejectedValueOnce(new ApiError(1001, '商户 × 产品重复'))
    await vm.saveBenefitRule()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), expect.stringContaining('该卡产品的权益'))
  })

  it('权益表单：商户 / 产品 / 单价必填', async () => {
    const wrapper = mountPage(MerchantsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreateBenefit()
    Object.assign(vm.benefitForm, { merchantId: '', productId: '', settlePrice: '' })
    await vm.saveBenefitRule()
    expect(mockedSaveBenefit).not.toHaveBeenCalled()
  })
})
