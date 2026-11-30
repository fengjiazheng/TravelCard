import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/order')>()
  return { ...actual, fetchProducts: vi.fn(), createOrder: vi.fn() }
})
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { createOrder, fetchProducts } from '../../api/order'
import { toast } from '../../utils/feedback'
import { saveChannelInfo } from '../../utils/session'
import { matchTierPrice, calcTotal } from '../../utils/price'
import OrderNewView from '../OrderNewView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedProducts = vi.mocked(fetchProducts)
const mockedCreate = vi.mocked(createOrder)
const mockedToast = vi.mocked(toast)

const products = [
  {
    id: 1,
    productName: '阳泉文旅权益年卡 2027',
    benefitDesc: '6 家景区',
    prices: [
      { channelType: 2, price: '98.00' },
      { channelType: 1, price: '93.00', minQty: 1, maxQty: 9999 },
      { channelType: 1, price: '88.00', minQty: 10000, maxQty: 200000 },
    ],
  },
]

type VM = {
  loadProduct: () => Promise<void>
  submit: () => Promise<void>
  setQty: (n: number) => void
  inc: () => void
  dec: () => void
  product: { id: number; productName: string } | null
  qty: number
  deliverMode: number
  matched: { price: string; minQty?: number | null; maxQty?: number | null } | null
  total: string
}

describe('OrderNewView（G1 团购下单）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedProducts.mockReset().mockResolvedValue(products)
    mockedCreate.mockReset().mockResolvedValue({ id: 9, orderNo: 'GH001', unitPrice: '88.00', totalAmount: '1760000.00', status: 0 })
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('采购单位（登录单位）与卡产品只读；快捷加减步长 1,000', async () => {
    saveChannelInfo({ channelName: '阳泉市总工会' })
    const wrapper = mountView(OrderNewView, { routerMock: createRouterMock({ path: '/orders/new' }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.product?.productName).toBe('阳泉文旅权益年卡 2027')
    const text = wrapper.text()
    expect(text).toContain('阳泉市总工会')
    expect(text).toContain('阳泉文旅权益年卡 2027')
    vm.inc()
    expect(vm.qty).toBe(2000)
    vm.dec()
    expect(vm.qty).toBe(1000)
    vm.setQty(0)
    expect(vm.qty).toBe(1)
    vm.setQty(500000)
    expect(vm.qty).toBe(200000)
  })

  it('阶梯价按卡量自动匹配并高亮（93 不足 1 万 / 88 ≥1 万）', async () => {
    const wrapper = mountView(OrderNewView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.qty).toBe(1000)
    expect(vm.matched?.price).toBe('93.00')
    const text = wrapper.text()
    expect(text).toContain('¥93.00')
    expect(text).toContain('¥88.00')
    // 高亮 93 那一档
    const onTier = wrapper.findAll('.tier.on').map((t) => t.text())
    expect(onTier.some((t) => t.includes('93.00'))).toBe(true)
    expect(onTier.some((t) => t.includes('88.00'))).toBe(false)
    vm.setQty(20000)
    await flush()
    expect(vm.matched?.price).toBe('88.00')
    expect(wrapper.findAll('.tier.on').some((t) => t.text().includes('88.00'))).toBe(true)
  })

  it('阶梯价没配区间时按默认门槛写「不足 1 万张 / 1 万张及以上」；重复门槛的备注不再显示', async () => {
    mockedProducts.mockResolvedValue([{ ...products[0], prices: [{ channelType: 1, price: '93.00', note: '' }, { channelType: 1, price: '88.00', note: '≥10000 张' }] }])
    const wrapper = mountView(OrderNewView)
    await flush()
    const tiers = wrapper.findAll('.tier').map((t) => t.text())
    expect(tiers[0]).toContain('不足 1 万张')
    expect(tiers[1]).toContain('1 万张及以上')
    expect(wrapper.text()).not.toContain('≥10000 张')
  })

  it('阶梯价备注不是门槛时（「限量 3000 张」）保留显示', async () => {
    mockedProducts.mockResolvedValue([{ ...products[0], prices: [{ channelType: 1, price: '93.00', note: '限量 3000 张' }, { channelType: 1, price: '88.00', note: '' }] }])
    const wrapper = mountView(OrderNewView)
    await flush()
    const notes = wrapper.findAll('.tier-body .muted').map((n) => n.text())
    expect(notes).toEqual(['限量 3000 张'])
  })

  it('卡量输入框：失焦后带千分位；带千分位的输入也能解析', async () => {
    const wrapper = mountView(OrderNewView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    const input = wrapper.find('.stepper input').element as HTMLInputElement
    expect(input.value).toBe('1,000')
    input.value = '20,000'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    expect(vm.qty).toBe(20000)
    expect(vm.matched?.price).toBe('88.00')
  })

  it('订单金额只读 = 卡量 × 单价（整数分运算）', async () => {
    const wrapper = mountView(OrderNewView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.total).toBe('93000.00')
    expect(wrapper.text()).toContain('¥93,000.00')
    vm.setQty(20000)
    await flush()
    expect(vm.total).toBe('1760000.00')
    expect(wrapper.text()).toContain('¥1,760,000.00')
    expect(calcTotal(3, '33.30')).toBe('99.90')
  })

  it('卡量校验（1~200000 整数）拦截提交', async () => {
    const wrapper = mountView(OrderNewView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    // 直接把输入框置为越界值（不走 setQty 的夹取）
    const input = wrapper.find('.stepper input').element as HTMLInputElement
    input.value = '0'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    await vm.submit()
    expect(mockedCreate).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('卡量须为 1~200,000 的整数')
    // 200001 同样拦截
    input.value = '200001'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    mockedCreate.mockClear()
    await vm.submit()
    expect(mockedCreate).not.toHaveBeenCalled()
  })

  it('提交 → POST /channel/orders {cardQty, deliverMode, requestId} → /orders/:id/contract', async () => {
    const rm = createRouterMock({ path: '/orders/new' })
    const wrapper = mountView(OrderNewView, { routerMock: rm })
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.setQty(20000)
    await vm.submit()
    expect(mockedCreate).toHaveBeenCalledWith({ cardQty: 20000, deliverMode: 1, requestId: expect.stringMatching(/^[0-9a-f-]{36}$/) })
    expect(rm.replace).toHaveBeenCalledWith('/orders/9/contract')
    expect(wrapper.text()).toContain('兑换码')
    mockedCreate.mockClear()
    rm.replace.mockClear()
    vm.deliverMode = 2
    await vm.submit()
    expect(mockedCreate).toHaveBeenCalledWith(expect.objectContaining({ deliverMode: 2 }))
    expect(rm.replace).toHaveBeenCalledWith('/orders/9/contract')
  })

  it('1001 卡量不合法 → 展示 msg，不跳转', async () => {
    mockedCreate.mockRejectedValueOnce(new ApiError(1001, '卡量不合法'))
    const rm = createRouterMock({ path: '/orders/new' })
    const wrapper = mountView(OrderNewView, { routerMock: rm })
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.submit()
    expect(wrapper.text()).toContain('卡量不合法')
    expect(rm.replace).not.toHaveBeenCalled()
  })

  it('产品加载失败：toast，不崩', async () => {
    mockedProducts.mockRejectedValueOnce(new ApiError(9001, '系统繁忙'))
    const wrapper = mountView(OrderNewView)
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('系统繁忙，请稍后重试')
    const vm = wrapper.vm as unknown as VM
    expect(vm.product).toBeNull()
    expect(matchTierPrice(1, [])).toBeNull()
  })
})
