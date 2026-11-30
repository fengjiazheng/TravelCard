import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/holder', () => ({ fetchHoldersVerify: vi.fn(), batchVerifyHolders: vi.fn(), fetchAbnormalHolders: vi.fn(), completeHolderDeletion: vi.fn() }))
vi.mock('../../api/product', () => ({ fetchProducts: vi.fn(), fetchPriceRules: vi.fn(), createProduct: vi.fn(), updateProduct: vi.fn(), savePriceRule: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { batchVerifyHolders, completeHolderDeletion, fetchAbnormalHolders, fetchHoldersVerify } from '../../api/holder'
import { fetchPriceRules, fetchProducts } from '../../api/product'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import HolderVerifyView from '../HolderVerifyView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchHoldersVerify)
const mockedBatch = vi.mocked(batchVerifyHolders)
const mockedAbnormal = vi.mocked(fetchAbnormalHolders)
const mockedComplete = vi.mocked(completeHolderDeletion)
const mockedProducts = vi.mocked(fetchProducts)
const mockedRules = vi.mocked(fetchPriceRules)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const rows = [
  { holderId: 1, holderMask: '李*', idCardTail: '8821', holderType: 1, verifyImgUrl: '/files/s1.png', verifyTime: '2026-11-25 10:00:00', cardId: 501, verifyStatus: 0 },
  { holderId: 2, holderMask: '王*', idCardTail: '4407', holderType: 1, verifyImgUrl: '/files/s2.png', verifyTime: '2026-11-25 11:00:00', cardId: 502, verifyStatus: 0 },
]

/** 第五轮 A1 的返回：一条删除申请（两张卡）、一条撤回授权（没有卡） */
const abnormalRows = [
  {
    holderId: 12,
    realNameMask: '张 *',
    idCardMask: '1403**********1234',
    mobileMask: '138****5678',
    kind: 2,
    kindName: '删除申请',
    revoked: true,
    holderType: 1,
    holderTypeName: '成人',
    changeTime: '2026-11-28 10:20:00',
    cards: [
      { cardId: 31, cardNoTail: '1234', status: 1, statusName: '有效' },
      { cardId: 32, cardNoTail: '5678', status: 3, statusName: '已冻结' },
    ],
  },
  {
    holderId: 13,
    realNameMask: '李 *',
    idCardMask: '1403**********4407',
    mobileMask: '139****0001',
    kind: 1,
    kindName: '撤回授权',
    revoked: true,
    holderType: 1,
    holderTypeName: '成人',
    changeTime: '2026-11-27 09:00:00',
    cards: [],
  },
]

type VM = {
  load: () => Promise<void>
  switchTab: (tab: string) => void
  pass: (row: { holderId: number }) => void
  openReject: (row: { holderId: number }) => void
  batchPass: () => Promise<void>
  submitReject: () => Promise<void>
  doBatch: (ids: number[], action: 'pass' | 'reject', reason?: string) => Promise<void>
  onSelectionChange: (rows: Array<{ holderId: number }>) => void
  rejectForm: Record<string, unknown>
  activeTab: string
  loadAbnormal: () => Promise<void>
  searchAbnormal: () => Promise<void>
  openComplete: (row: { holderId: number; kind?: number; realNameMask?: string }) => void
  submitComplete: () => Promise<void>
  abnormalKind: number | ''
  completeForm: Record<string, unknown>
  completeVisible: boolean
}

function mountAbnormal() {
  return mountPage(HolderVerifyView, { routerMock: createRouterMock({ path: '/holders/verify', query: { tab: 'abnormal' } }) })
}

describe('HolderVerifyView（B5 实名审核 + 异常实名）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedFetch.mockReset().mockResolvedValue({ list: rows, total: 12, pageNo: 1, pageSize: 20 })
    mockedBatch.mockReset().mockResolvedValue({ success: 1, failed: [] })
    mockedAbnormal.mockReset().mockResolvedValue({ list: abnormalRows, total: 2, pageNo: 1, pageSize: 20 })
    mockedComplete.mockReset().mockResolvedValue({ ok: true, holderId: 12 })
    mockedProducts.mockReset().mockResolvedValue({ list: [{ id: 1, productName: '年卡' }], total: 1, pageNo: 1, pageSize: 100 })
    mockedRules.mockReset().mockResolvedValue([{ id: 4, productId: 1, channelType: 3, price: '49.00', stockLimit: 3000, soldCount: 1280 }])
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('默认 verifyStatus=0；指标：待审数 = total、学生卡余量 = 限量 − 已售、有「异常实名」页签', async () => {
    const wrapper = mountPage(HolderVerifyView, { routerMock: createRouterMock({ path: '/holders/verify' }) })
    await flush()
    expect(mockedFetch.mock.calls[0][0]).toMatchObject({ verifyStatus: 0, pageNo: 1, pageSize: 20 })
    const text = wrapper.text()
    expect(text).toContain('12')
    expect(text).toContain('1720')
    expect(text).toContain('异常实名')
    expect(text).toContain('李*')
    expect(text).toContain('8821')
    expect(text).toContain('2026-11-25 10:00')
    expect(text).not.toContain('1403')
    // 学生证照片：后端给的是数组，取第一张做缩略图
    expect(wrapper.findAll('.queue-photo').length).toBe(2)
    // 待审页签不去拉异常实名列表
    expect(mockedAbnormal).not.toHaveBeenCalled()
  })

  it('读取 route.query.verifyStatus / tab=abnormal', async () => {
    const wrapper = mountPage(HolderVerifyView, { routerMock: createRouterMock({ path: '/holders/verify', query: { verifyStatus: '2' } }) })
    await flush()
    expect((wrapper.vm as unknown as VM).activeTab).toBe('rejected')
    expect(mockedFetch.mock.calls[0][0]).toMatchObject({ verifyStatus: 2 })
    cleanUp()
    const w2 = mountPage(HolderVerifyView, { routerMock: createRouterMock({ path: '/holders/verify', query: { tab: 'abnormal' } }) })
    await flush()
    expect((w2.vm as unknown as VM).activeTab).toBe('abnormal')
    // 工作台「去处理」跳过来：进页面自动加载异常实名列表，不拉待审列表
    expect(mockedAbnormal).toHaveBeenCalledWith({ kind: '', pageNo: 1, pageSize: 20 })
    expect(mockedFetch).toHaveBeenCalledTimes(1)
  })

  it('异常实名页签：列表、类型筛选、数量；撤回授权没有操作', async () => {
    const wrapper = mountAbnormal()
    await flush()
    const text = wrapper.text()
    expect(text).toContain('张 *')
    expect(text).toContain('1403**********1234')
    expect(text).toContain('138****5678')
    expect(text).toContain('删除申请')
    expect(text).toContain('撤回授权')
    expect(text).toContain('…1234')
    expect(text).toContain('有效')
    expect(text).toContain('…5678')
    expect(text).toContain('已冻结')
    expect(text).toContain('2026-11-28 10:20')
    expect(text).toContain('共 2 条')
    // 删除申请一行有「办结删除」，撤回授权一行没有
    expect(wrapper.findAll('button').filter((b) => b.text() === '办结删除')).toHaveLength(1)
    const vm = wrapper.vm as unknown as VM
    vm.openComplete(abnormalRows[1])
    await flush()
    expect(wrapper.text()).not.toContain('确认办结')
    // 筛选：只看删除申请
    vm.abnormalKind = 2
    vm.searchAbnormal()
    await flush()
    expect(mockedAbnormal).toHaveBeenLastCalledWith({ kind: 2, pageNo: 1, pageSize: 20 })
  })

  it('异常实名页签：空列表显示「没有待处理的异常实名」', async () => {
    mockedAbnormal.mockResolvedValueOnce({ list: [], total: 0, pageNo: 1, pageSize: 20 })
    const wrapper = mountAbnormal()
    await flush()
    expect(wrapper.text()).toContain('没有待处理的异常实名')
  })

  it('办结删除：确认里写清后果 → 调接口（备注可不填）→ 成功提示并刷新列表', async () => {
    const wrapper = mountAbnormal()
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openComplete(abnormalRows[0])
    await flush()
    const dialog = wrapper.findAll('.el-dialog').find((d) => d.text().includes('办结删除'))
    expect(dialog).toBeDefined()
    expect(dialog!.text()).toContain('办结后这位持有人的姓名、证件号、手机号会被清除，名下的卡不能核销。确认办结？')
    expect(dialog!.text()).toContain('张 *')
    mockedAbnormal.mockClear()
    await vm.submitComplete()
    await flush()
    expect(mockedComplete).toHaveBeenCalledWith(12, {})
    expect(mockedSuccess).toHaveBeenCalledWith('已办结，实名信息已清除')
    expect(mockedAbnormal).toHaveBeenCalledTimes(1)
    expect(vm.completeVisible).toBe(false)
    // 填了备注就带上
    vm.openComplete(abnormalRows[0])
    Object.assign(vm.completeForm, { remark: ' 已电话确认 ' })
    await vm.submitComplete()
    await flush()
    expect(mockedComplete).toHaveBeenLastCalledWith(12, { remark: '已电话确认' })
  })

  it('办结删除：点取消不调接口；接口失败展示原因并保留弹层', async () => {
    const wrapper = mountAbnormal()
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openComplete(abnormalRows[0])
    await flush()
    const cancel = wrapper.findAll('.el-dialog').find((d) => d.text().includes('办结删除'))!.findAll('button').find((b) => b.text() === '取消')!
    ;(cancel.element as HTMLButtonElement).click()
    await flush()
    expect(mockedComplete).not.toHaveBeenCalled()
    expect(vm.completeVisible).toBe(false)

    vm.openComplete(abnormalRows[0])
    await flush()
    mockedComplete.mockRejectedValueOnce(new Error('这位持卡人没有待处理的删除申请'))
    await vm.submitComplete()
    await flush()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '办结失败')
    expect(vm.completeVisible).toBe(true)
  })

  it('单条通过 → #67 {holderIds, action: pass}', async () => {
    const wrapper = mountPage(HolderVerifyView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.pass(rows[0])
    await flush()
    expect(mockedBatch).toHaveBeenCalledWith({ holderIds: [1], action: 'pass', reason: undefined })
    expect(mockedSuccess).toHaveBeenCalledWith(expect.stringContaining('已通过 1 条'))
  })

  it('驳回原因必选；原因 + 备注一起提交', async () => {
    const wrapper = mountPage(HolderVerifyView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openReject(rows[0])
    await vm.submitReject()
    expect(mockedBatch).not.toHaveBeenCalled()
    expect(vm.rejectForm.reason).toBe('')
    Object.assign(vm.rejectForm, { reason: '模糊不清', remark: '照片反光' })
    await vm.submitReject()
    expect(mockedBatch).toHaveBeenCalledWith({ holderIds: [1], action: 'reject', reason: '模糊不清：照片反光' })
  })

  it('批量通过仅对当前页勾选项、二次确认；结果 {success, failed} 要展示', async () => {
    mockedBatch.mockResolvedValueOnce({ success: 1, failed: [{ holderId: 2, reason: '状态不允许' }] })
    const wrapper = mountPage(HolderVerifyView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.onSelectionChange([rows[0], rows[1]])
    await vm.batchPass()
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('2 条'), '批量通过', expect.anything())
    expect(mockedBatch).toHaveBeenCalledWith({ holderIds: [1, 2], action: 'pass', reason: undefined })
    expect(mockedSuccess).toHaveBeenCalledWith(expect.stringContaining('失败 1 条'))
    mockedConfirm.mockResolvedValueOnce(false)
    mockedBatch.mockClear()
    await vm.batchPass()
    expect(mockedBatch).not.toHaveBeenCalled()
  })
})
