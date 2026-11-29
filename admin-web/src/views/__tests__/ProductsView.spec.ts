import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/product', () => ({ fetchProducts: vi.fn(), createProduct: vi.fn(), updateProduct: vi.fn(), fetchPriceRules: vi.fn(), savePriceRule: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { createProduct, fetchPriceRules, fetchProducts, savePriceRule, updateProduct } from '../../api/product'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import ProductsView from '../ProductsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedProducts = vi.mocked(fetchProducts)
const mockedCreate = vi.mocked(createProduct)
const mockedUpdate = vi.mocked(updateProduct)
const mockedRules = vi.mocked(fetchPriceRules)
const mockedSaveRule = vi.mocked(savePriceRule)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const products = { list: [{ id: 1, productName: '阳泉文旅权益年卡 2027', validDays: 365, realnameLimitDays: 90, sort: 1, status: 1 }], total: 1, pageNo: 1, pageSize: 20 }
const rules = [
  { id: 1, productId: 1, channelType: 2, price: '98.00', minQty: 1, maxQty: 999999, stockLimit: 0, soldCount: 100, status: 1 },
  { id: 4, productId: 1, channelType: 3, price: '49.00', minQty: 1, maxQty: 999999, stockLimit: 3000, soldCount: 1280, status: 1 },
]

type VM = {
  openCreateRule: () => void
  openEditRule: (r: (typeof rules)[number]) => void
  saveRule: () => Promise<void>
  openCreateProduct: () => void
  saveProduct: () => Promise<void>
  openEditProduct: (p: { id: number; productName: string; status?: number }) => void
  toggleStatus: (p: { id: number; productName: string; status?: number }) => Promise<void>
  needSuperPassword: boolean
  ruleForm: Record<string, unknown>
  productForm: Record<string, unknown>
}

describe('ProductsView（B2 卡产品与价格规则）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'SUPER_ADMIN' })
    mockedProducts.mockReset().mockResolvedValue(products)
    mockedRules.mockReset().mockResolvedValue(rules)
    mockedCreate.mockReset().mockResolvedValue({ id: 2, goodsId: 9 })
    mockedUpdate.mockReset().mockResolvedValue(true)
    mockedSaveRule.mockReset().mockResolvedValue(true)
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('渲染产品列表与价格规则（按产品）', async () => {
    const wrapper = mountPage(ProductsView, { routerMock: createRouterMock({ path: '/products' }) })
    await flush()
    const text = wrapper.text()
    expect(mockedProducts.mock.calls[0][0]).toEqual({ pageNo: 1, pageSize: 20 })
    expect(mockedRules).toHaveBeenCalledWith(1)
    expect(text).toContain('阳泉文旅权益年卡 2027')
    expect(text).toContain('¥98.00')
    expect(text).toContain('¥49.00')
    // 已售单独一列
    expect(wrapper.findAll('.el-table__row').some((r) => r.text().includes('1,280'))).toBe(true)
    expect(text).toContain('市民')
    expect(text).toContain('学生')
  })

  it('规则表单校验：min < max、单价 0.01~9999.00', async () => {
    const wrapper = mountPage(ProductsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreateRule()
    await flush()
    Object.assign(vm.ruleForm, { price: '0', minQty: 100, maxQty: 50 })
    await vm.saveRule()
    expect(mockedSaveRule).not.toHaveBeenCalled()
    expect(vm.ruleForm).toMatchObject({ price: '0' })
    Object.assign(vm.ruleForm, { price: '10000', minQty: 1, maxQty: 100 })
    await vm.saveRule()
    expect(mockedSaveRule).not.toHaveBeenCalled()
    Object.assign(vm.ruleForm, { price: '98.00', minQty: 1, maxQty: 100, stockLimit: 0, channelType: 2 })
    await vm.saveRule()
    expect(mockedSaveRule).toHaveBeenCalledTimes(1)
    expect(mockedSaveRule.mock.calls[0][0]).toMatchObject({ productId: 1, channelType: 2, price: '98.00', minQty: 1, maxQty: 100 })
    expect(mockedSaveRule.mock.calls[0][0].superPassword).toBeUndefined()
  })

  it('修改学生卡限量：弹出超管二次确认并带 superPassword；2002 提示仅超管可改', async () => {
    const wrapper = mountPage(ProductsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openEditRule(rules[1])
    await flush()
    expect(vm.needSuperPassword).toBe(false)
    Object.assign(vm.ruleForm, { stockLimit: 5000 })
    await flush()
    expect(vm.needSuperPassword).toBe(true)
    // 没填超管密码被前端拦截
    await vm.saveRule()
    expect(mockedSaveRule).not.toHaveBeenCalled()
    Object.assign(vm.ruleForm, { superPassword: 'pw' })
    mockedSaveRule.mockRejectedValueOnce(new ApiError(2002, '仅超管可修改学生卡限量'))
    await vm.saveRule()
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('学生卡限量'), '修改学生卡限量', expect.anything())
    expect(mockedSaveRule).toHaveBeenCalledWith(expect.objectContaining({ id: 4, stockLimit: 5000, superPassword: 'pw' }))
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '只有超级管理员能修改学生卡限量')
  })

  it('新增产品（#52）与上下架（#53 PUT）', async () => {
    const wrapper = mountPage(ProductsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreateProduct()
    await flush()
    Object.assign(vm.productForm, { productName: '新年卡', validDays: 365, realnameLimitDays: 90 })
    await vm.saveProduct()
    await flush()
    expect(mockedCreate).toHaveBeenCalledWith(expect.objectContaining({ productName: '新年卡', validDays: 365, realnameLimitDays: 90 }))
    expect(mockedSuccess).toHaveBeenCalledWith('产品已创建')

    await vm.toggleStatus({ id: 1, productName: '阳泉文旅权益年卡 2027', status: 1 })
    expect(mockedUpdate).toHaveBeenCalledWith(1, expect.objectContaining({ status: 0 }))
    expect(mockedSuccess).toHaveBeenCalledWith('已下架')
  })
})
