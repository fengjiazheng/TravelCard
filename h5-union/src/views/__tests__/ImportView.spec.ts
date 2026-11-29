import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/order', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/order')>()
  return { ...actual, fetchOrder: vi.fn() }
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
import { fetchOrder, type ChannelOrder } from '../../api/order'
import { importRoster } from '../../api/upload'
import { saveBlob } from '../../utils/download'
import { toast } from '../../utils/feedback'
import ImportView from '../ImportView.vue'
import { blobText, cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

vi.mock('../../utils/download', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/download')>()),
  saveBlob: vi.fn(),
}))

const mockedOrder = vi.mocked(fetchOrder)
const mockedImport = vi.mocked(importRoster)
const mockedSaveBlob = vi.mocked(saveBlob)
const mockedToast = vi.mocked(toast)

const order: ChannelOrder = { id: 9, orderNo: 'GH20261126001', cardQty: 500, status: 2, deliverMode: 2, totalAmount: '46500.00' }

type VM = {
  downloadTemplate: () => void
  onFile: (f: File) => Promise<void>
  result: unknown
  order: ChannelOrder | null
}

describe('ImportView（G3 名单导入）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedOrder.mockReset().mockResolvedValue(order)
    mockedImport.mockReset().mockResolvedValue({ total: 500, success: 487, failed: 13, errors: [{ row: 12, reason: '身份证号校验位错误', value: '1403…12X' }, { row: 45, reason: '该身份证已持有 2 张卡', value: '1403…567' }], errorFileUrl: 'https://…/err.xlsx' })
    mockedSaveBlob.mockReset()
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('模板下载：生成带表头的 CSV（不能加依赖放不了二进制 xlsx）', async () => {
    const wrapper = mountView(ImportView, { routerMock: createRouterMock({ path: '/orders/9/import', params: { id: '9' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.downloadTemplate()
    expect(mockedSaveBlob).toHaveBeenCalledTimes(1)
    const [blob, name] = mockedSaveBlob.mock.calls[0]
    expect(name).toBe('名单导入模板.csv')
    const text = await blobText(blob)
    expect(text).toContain('姓名,手机号,身份证号')
    expect(mockedToast).toHaveBeenCalledWith(expect.stringContaining('模板已下载'))
  })

  it('导入结果：总行数 / 成功开卡数 / 错误行数 / 错误示例（行号 + 原因 + 脱敏值）/ 下载错误行', async () => {
    const wrapper = mountView(ImportView, { routerMock: createRouterMock({ path: '/orders/9/import', params: { id: '9' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onFile(new File(['x'], 'roster.xlsx'))
    await flush()
    expect(mockedImport).toHaveBeenCalledWith(9, expect.any(File))
    const text = wrapper.text()
    expect(text).toContain('500')
    expect(text).toContain('487')
    expect(text).toContain('13')
    expect(text).toContain('身份证号校验位错误')
    expect(text).toContain('1403…12X')
    expect(text).toContain('下载错误行')
    expect(text).toContain('err.xlsx')
  })

  it('1001（未付款确认 / 文件格式不符）展示 msg', async () => {
    mockedImport.mockRejectedValueOnce(new ApiError(1001, '请先确认收款'))
    const wrapper = mountView(ImportView, { routerMock: createRouterMock({ path: '/orders/9/import', params: { id: '9' } }) })
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onFile(new File(['x'], 'roster.xlsx'))
    expect(wrapper.text()).toContain('请先确认收款')
    mockedImport.mockRejectedValueOnce(new ApiError(1001, '文件格式不符，请使用模板'))
    await vm.onFile(new File(['x'], 'roster.xlsx'))
    expect(wrapper.text()).toContain('文件格式不符')
  })

  it('未付款确认时（status≠2）不提供上传；页面说明文案存在', async () => {
    mockedOrder.mockResolvedValueOnce({ ...order, status: 1 })
    const wrapper = mountView(ImportView, { routerMock: createRouterMock({ path: '/orders/9/import', params: { id: '9' } }) })
    await flush()
    const text = wrapper.text()
    expect(text).toContain('尚未确认收款')
    expect(text).toContain('不整批回滚')
    expect(text).toContain('已成功的行跳过')
    expect(text).toContain('姓名 / 手机号 / 身份证号')
    const vm = wrapper.vm as unknown as VM
    await vm.onFile(new File(['x'], 'roster.xlsx'))
    expect(mockedImport).not.toHaveBeenCalled()
  })

  it('模板 CSV 文案 / 说明文案', async () => {
    const wrapper = mountView(ImportView, { routerMock: createRouterMock({ path: '/orders/9/import', params: { id: '9' } }) })
    await flush()
    const text = wrapper.text()
    expect(text).toContain('姓名 / 手机号 / 身份证号')
    expect(text).toContain('≤ 5,000 行')
    expect(text).toContain('有效期自「开卡日」起算 365 天')
    expect(mockedToast).not.toHaveBeenCalledWith(expect.stringContaining('导出失败'))
  })
})
