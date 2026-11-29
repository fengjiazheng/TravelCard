import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/order')>()
  return { ...actual, fetchOrder: vi.fn(), saveContract: vi.fn(), saveInvoice: vi.fn(), submitOrder: vi.fn() }
})
vi.mock('../../api/upload', () => ({ uploadFile: vi.fn(), UPLOAD_TIMEOUT: 60000, importRoster: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn().mockResolvedValue(true),
  loading: vi.fn(),
  hideLoading: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { fetchOrder, saveContract, saveInvoice, submitOrder, type ChannelOrder } from '../../api/order'
import { uploadFile } from '../../api/upload'
import { toast } from '../../utils/feedback'
import { saveChannelInfo } from '../../utils/session'
import ContractInvoiceView from '../ContractInvoiceView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedOrder = vi.mocked(fetchOrder)
const mockedSaveContract = vi.mocked(saveContract)
const mockedSaveInvoice = vi.mocked(saveInvoice)
const mockedSubmit = vi.mocked(submitOrder)
const mockedUpload = vi.mocked(uploadFile)
const mockedToast = vi.mocked(toast)

const order: ChannelOrder = {
  id: 9,
  orderNo: 'GH20261126001',
  cardQty: 20000,
  unitPrice: '88.00',
  totalAmount: '1760000.00',
  status: 0,
  deliverMode: 1,
  payAccount: { accountName: '阳泉文旅运营有限公司', bankName: '阳泉银行 XX 支行', accountNo: '0353 0110 0000 1234' },
}

type VM = {
  load: () => Promise<void>
  onContractFile: (f: File) => Promise<void>
  submitInvoice: () => Promise<void>
  onSubmitOrder: () => Promise<void>
  nextStep: () => void
  invoice: { invoiceTitle: string; invoiceTaxNo: string; invoiceType: number }
  contractUrl: string
  order: ChannelOrder | null
}

function mount(params: Record<string, string> = { id: '9' }) {
  const rm = createRouterMock({ path: '/orders/9/contract', params })
  const wrapper = mountView(ContractInvoiceView, { routerMock: rm })
  return { rm, wrapper }
}

describe('ContractInvoiceView（G2 合同与发票）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveChannelInfo({ channelName: '阳泉市总工会' })
    mockedOrder.mockReset().mockResolvedValue(order)
    mockedSaveContract.mockReset().mockResolvedValue({ contractFileUrl: '/files/c.pdf' })
    mockedSaveInvoice.mockReset().mockResolvedValue(true)
    mockedSubmit.mockReset().mockResolvedValue(true)
    mockedUpload.mockReset().mockResolvedValue({ url: '/files/c.pdf' })
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('渲染订单信息 / 收款信息（户名、开户行、账号）/「转账请备注团购单号」', async () => {
    const { wrapper } = mount()
    await flush()
    expect(mockedOrder).toHaveBeenCalledWith(9)
    const text = wrapper.text()
    expect(text).toContain('GH20261126001')
    expect(text).toContain('¥1,760,000.00')
    expect(text).toContain('阳泉文旅运营有限公司')
    expect(text).toContain('阳泉银行 XX 支行')
    expect(text).toContain('0353 0110 0000 1234')
    expect(text).toContain('转账请备注团购单号')
    // 抬头默认单位名称（input 的 value 不进 wrapper.text()，直接读输入框）
    expect((wrapper.find('#invoice-title').element as HTMLInputElement).value).toBe('阳泉市总工会')
  })

  it('合同上传：选文件 → #98 取 URL → #43 提交；1001（付款确认后不可替换）展示 msg', async () => {
    const { wrapper } = mount()
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onContractFile(new File(['pdf'], 'c.pdf', { type: 'application/pdf' }))
    expect(mockedUpload).toHaveBeenCalledWith(expect.any(File), 'contract')
    expect(mockedSaveContract).toHaveBeenCalledWith(9, '/files/c.pdf')
    expect(vm.contractUrl).toBe('/files/c.pdf')
    mockedSaveContract.mockRejectedValueOnce(new ApiError(1001, '付款确认后不可替换'))
    await vm.onContractFile(new File(['pdf'], 'c2.pdf', { type: 'application/pdf' }))
    expect(wrapper.text()).toContain('付款确认后不可替换')
  })

  it('税号校验（15 / 18 / 20 位）：拦截非法；合法 → #44 {invoiceTitle, invoiceTaxNo, invoiceType}', async () => {
    const { wrapper } = mount()
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.invoice.invoiceTitle = '阳泉市总工会'
    vm.invoice.invoiceTaxNo = '123'
    await vm.submitInvoice()
    expect(mockedSaveInvoice).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('税号须为 15 / 18 / 20 位')
    vm.invoice.invoiceTaxNo = '11140300XXXXXXXXXX'
    await vm.submitInvoice()
    expect(mockedSaveInvoice).toHaveBeenCalledWith(9, { invoiceTitle: '阳泉市总工会', invoiceTaxNo: '11140300XXXXXXXXXX', invoiceType: 1 })
    vm.invoice.invoiceType = 2
    await vm.submitInvoice()
    expect(mockedSaveInvoice).toHaveBeenLastCalledWith(9, expect.objectContaining({ invoiceType: 2 }))
  })

  it('提交（#42）：status → 待付款后回列表；1001（未上传合同 / 已提交）展示 msg 不跳转', async () => {
    const { rm, wrapper } = mount()
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onSubmitOrder()
    expect(mockedSubmit).toHaveBeenCalledWith(9, expect.stringMatching(/^[0-9a-f-]{36}$/))
    expect(rm.replace).toHaveBeenCalledWith('/')
    mockedSubmit.mockRejectedValueOnce(new ApiError(1001, '请先上传合同'))
    rm.replace.mockClear()
    await vm.onSubmitOrder()
    expect(mockedToast).toHaveBeenCalledWith('请先上传合同')
    expect(rm.replace).not.toHaveBeenCalled()
  })

  it('「下一步」按发放模式指向 G3 / G4；未到执行中时提示', async () => {
    const { rm, wrapper } = mount()
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.nextStep()
    expect(mockedToast).toHaveBeenCalledWith('款项由运营在后台确认后才能发放')
    mockedOrder.mockResolvedValueOnce({ ...order, status: 2, deliverMode: 2 })
    await vm.load()
    vm.nextStep()
    expect(rm.push).toHaveBeenCalledWith('/orders/9/import')
    mockedOrder.mockResolvedValueOnce({ ...order, status: 2, deliverMode: 1 })
    await vm.load()
    vm.nextStep()
    expect(rm.push).toHaveBeenCalledWith('/orders/9/codes')
  })

  it('2002 非本单位 → 回列表', async () => {
    mockedOrder.mockRejectedValueOnce(new ApiError(2002, '非本单位'))
    const { rm } = mount()
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('非本单位团购单')
    expect(rm.replace).toHaveBeenCalledWith('/')
  })

  it('付款确认后（status=2 / payStatus=1）不可再替换合同、按钮置为已提交', async () => {
    mockedOrder.mockResolvedValueOnce({ ...order, status: 2 })
    const { wrapper } = mount()
    await flush()
    const text = wrapper.text()
    expect(text).toContain('付款确认后不可替换')
    expect(text).toContain('已提交并确认收款')
  })
})
