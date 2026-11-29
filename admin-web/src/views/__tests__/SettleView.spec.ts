import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/settle', () => ({
  fetchSettlePreview: vi.fn(),
  generateStatements: vi.fn(),
  confirmCap: vi.fn(),
  regenerateStatement: vi.fn(),
  payStatement: vi.fn(),
  exportStatement: vi.fn(),
  fetchStatementItems: vi.fn(),
}))
vi.mock('../../api/merchant', () => ({ fetchMerchants: vi.fn(), createMerchant: vi.fn(), updateMerchant: vi.fn() }))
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
import { fetchMerchants } from '../../api/merchant'
import { confirmCap, exportStatement, fetchSettlePreview, fetchStatementItems, generateStatements, payStatement, regenerateStatement } from '../../api/settle'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import SettleView from '../SettleView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedMerchants = vi.mocked(fetchMerchants)

const mockedPreview = vi.mocked(fetchSettlePreview)
const mockedGenerate = vi.mocked(generateStatements)
const mockedCap = vi.mocked(confirmCap)
const mockedRegen = vi.mocked(regenerateStatement)
const mockedPay = vi.mocked(payStatement)
const mockedExport = vi.mocked(exportStatement)
const mockedItems = vi.mocked(fetchStatementItems)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const preview = {
  statements: [
    { id: 1, merchantId: 1, merchantName: '娘子关景区', verifyCount: 812, unitPrice: '25.00', countAmount: '20300.00', adjustAmount: '0.00', capDeduction: '-3860.00', payableAmount: '16440.00', status: 0 },
    { id: 2, merchantId: 2, merchantName: '藏山景区', verifyCount: 604, unitPrice: '25.00', countAmount: '15100.00', adjustAmount: '0.00', capDeduction: '-1760.00', payableAmount: '13340.00', status: 2 },
    { id: 3, merchantId: 4, merchantName: '固关长城', verifyCount: 361, unitPrice: '18.00', countAmount: '6498.00', adjustAmount: '-180.00', capDeduction: '0.00', payableAmount: '6318.00', status: 4 },
    { merchantId: 5, merchantName: '翠枫山', verifyCount: 298, unitPrice: '18.00', countAmount: '5364.00', adjustAmount: '0.00', capDeduction: '0.00', payableAmount: '5364.00', status: 1 },
  ],
  capList: [
    { cardId: 501, cardNoTail: '1234', holderMask: '张*', totalCount: 3, totalAmount: '75.00', overCap: '41.70', suggestDeduction: '41.70', byMerchant: [{ merchantName: '娘子关景区', amount: '25.00' }, { merchantName: '藏山景区', amount: '16.70' }] },
  ],
  capTotal: '5940.00',
}

type VM = {
  load: () => Promise<void>
  onGenerate: () => Promise<void>
  actionsOf: (r: { status: number }) => string[]
  openDetail: (r: { id?: number }) => Promise<void>
  openCap: (r: { id?: number; merchantId: number; merchantName: string; countAmount: string }) => void
  submitCap: () => Promise<void>
  capForm: Record<string, any>
  onRegenerate: (r: { id?: number }) => Promise<void>
  openPay: (r: { id?: number }) => Promise<void>
  submitPay: () => Promise<void>
  payForm: Record<string, any>
  onExport: (r: { id?: number; merchantName: string }) => Promise<void>
  month: string
  statements: unknown[]
}

function mount(role: 'OPERATOR' | 'FINANCE' | 'SUPER_ADMIN', query: Record<string, string> = {}) {
  saveAdminSession({ token: 't', roleCode: role })
  return mountPage(SettleView, { routerMock: createRouterMock({ path: '/settle', query }) })
}

describe('SettleView（B9 结算管理）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedPreview.mockReset().mockResolvedValue(preview)
    mockedGenerate.mockReset().mockResolvedValue({ generated: 6 })
    mockedCap.mockReset().mockResolvedValue(true)
    mockedRegen.mockReset().mockResolvedValue({ version: 2, status: 1, confirmDeadline: '2026-12-06' })
    mockedPay.mockReset().mockResolvedValue(true)
    mockedExport.mockReset().mockResolvedValue(undefined)
    mockedItems.mockReset().mockResolvedValue({ list: [{ itemType: 1, verifyTime: '2026-11-26 09:12:33', cardNoTail: '1234', holderMask: '张*', operatorName: '张师傅', amount: '25.00' }], total: 1, pageNo: 1, pageSize: 20 })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
    mockedMerchants.mockReset().mockResolvedValue({ list: [{ id: 1, merchantName: '娘子关景区' }, { id: 2, merchantName: '藏山景区' }], total: 2, pageNo: 1, pageSize: 100 })
  })
  afterEach(cleanUp)

  it('按 month 拉预览；route.query.month / status 预置状态筛选；合计行 = 按次 − 红字 − 封顶', async () => {
    const wrapper = mount('FINANCE', { status: '0', month: '2026-10' })
    await flush()
    expect(mockedPreview).toHaveBeenCalledWith('2026-10')
    const vm = wrapper.vm as unknown as VM & { statusFilter: number | '' }
    expect(vm.month).toBe('2026-10')
    expect(vm.statusFilter).toBe(0)
    let text = wrapper.text()
    expect(text).toContain('娘子关景区')
    expect(text).toContain('¥20,300.00')
    expect(text).toContain('−¥3,860.00')
    expect(text).toContain('¥16,440.00')
    // 只看待确认核减：藏山（已确认）不在结算单列表里
    const statementRows = wrapper.findAll('.el-table')[0].findAll('.el-table__row').map((r) => r.text())
    expect(statementRows).toHaveLength(1)
    expect(statementRows.some((t) => t.includes('藏山景区'))).toBe(false)
    // 取消状态筛选：合计 = 全部结算单
    vm.statusFilter = ''
    await flush()
    text = wrapper.text()
    expect(wrapper.findAll('.el-table')[0].findAll('.el-table__row')).toHaveLength(4)
    // 20300 + 15100 + 6498 + 5364 = 47262.00
    expect(text).toContain('¥47,262.00')
    // 应结 = 16440 + 13340 + 6318 + 5364 = 41462.00
    expect(text).toContain('¥41,462.00')
    expect(text).toContain('¥5,940.00')
    expect(text).toContain('娘子关景区 ¥25.00；藏山景区 ¥16.70')
  })

  it('settleActions 驱动按钮：财务见「确认核减」「登记付款」，运营见「重出单」，待确认只读', async () => {
    const fin = mount('FINANCE')
    await flush()
    const fvm = fin.vm as unknown as VM
    expect(fvm.actionsOf(preview.statements[0])).toContain('cap')
    expect(fvm.actionsOf(preview.statements[1])).toContain('pay')
    expect(fvm.actionsOf(preview.statements[2])).not.toContain('regenerate')
    expect(fvm.actionsOf(preview.statements[3])).toEqual(['detail', 'export'])
    const finButtons = fin.findAll('.el-table button').map((b) => b.text())
    expect(finButtons).toContain('确认核减并发出')
    expect(finButtons).toContain('登记付款')
    expect(finButtons).not.toContain('重出单')
    cleanUp()
    const ops = mount('OPERATOR')
    await flush()
    const ovm = ops.vm as unknown as VM
    expect(ovm.actionsOf(preview.statements[0])).not.toContain('cap')
    expect(ovm.actionsOf(preview.statements[2])).toContain('regenerate')
    const opsButtons = ops.findAll('.el-table button').map((b) => b.text())
    expect(opsButtons).toContain('重出单')
    expect(opsButtons).toContain('异议')
    expect(opsButtons).toContain('复核')
    expect(opsButtons).not.toContain('确认核减并发出')
    expect(opsButtons).not.toContain('登记付款')
  })

  it('预览接口缺 id 的行：操作禁用并提示「缺少 id」', async () => {
    const wrapper = mount('FINANCE')
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCap(preview.statements[3] as never)
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), expect.stringContaining('缺少 id'))
    expect(vm.capForm.id).toBe(0)
    expect(wrapper.text()).toContain('缺少 id')
  })

  it('生成结算单：二次确认 → #80(month, requestId)', async () => {
    const wrapper = mount('FINANCE')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onGenerate()
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedGenerate).toHaveBeenCalledWith(vm.month, expect.stringMatching(/^[0-9a-f-]{36}$/))
    expect(mockedSuccess).toHaveBeenCalledWith('已生成 6 张结算单')
  })

  it('确认封顶核减：金额须 ≤ 0 且不超出按次金额 → #81；7003 提示重新填写', async () => {
    const wrapper = mount('FINANCE')
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCap(preview.statements[0])
    // 该景区在超封顶清单里的建议核减额（娘子关 25.00）
    expect(vm.capForm.capDeduction).toBe('-25.00')
    expect(vm.capForm.adjustments).toEqual([expect.objectContaining({ cardId: 501, amount: '41.70' })])
    Object.assign(vm.capForm, { capDeduction: '100' })
    await vm.submitCap()
    expect(mockedCap).not.toHaveBeenCalled()
    Object.assign(vm.capForm, { capDeduction: '-99999' })
    await vm.submitCap()
    expect(mockedCap).not.toHaveBeenCalled()
    Object.assign(vm.capForm, { capDeduction: '-3860.00', adjustments: [{ cardId: 501, cardNoTail: '1234', amount: '41.70', reason: '' }] })
    await vm.submitCap()
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('−¥3,860.00'), '确认封顶核减并发出', expect.anything())
    expect(mockedCap).toHaveBeenCalledWith(1, { capDeduction: '-3860.00', adjustments: undefined, requestId: expect.stringMatching(/^[0-9a-f-]{36}$/) })
    // 填了原因的单卡调整才会提交
    Object.assign(vm.capForm, { capDeduction: '-3860.00', adjustments: [{ cardId: 501, cardNoTail: '1234', amount: '41.70', reason: '现场核实' }] })
    mockedConfirm.mockResolvedValueOnce(false)
    await vm.submitCap()
    expect(mockedCap).toHaveBeenCalledTimes(1)
    await vm.submitCap()
    expect(mockedCap).toHaveBeenLastCalledWith(1, { capDeduction: '-3860.00', adjustments: [{ cardId: 501, amount: '41.70', reason: '现场核实' }], requestId: expect.any(String) })
    mockedCap.mockRejectedValueOnce(new ApiError(7003, '封顶核减金额无效'))
    Object.assign(vm.capForm, { capDeduction: '-3860.00' })
    await vm.submitCap()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), expect.stringContaining('核减金额无效'))
  })

  it('重出单（O/S）：二次确认 → #82；7002 提示仅「有异议」可操作', async () => {
    const wrapper = mount('OPERATOR')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.onRegenerate(preview.statements[2])
    expect(mockedRegen).toHaveBeenCalledWith(3, expect.stringMatching(/^[0-9a-f-]{36}$/))
    expect(mockedSuccess).toHaveBeenCalledWith('已重出结算单，景区须在 2026-12-06 前确认')
    mockedRegen.mockRejectedValueOnce(new ApiError(7002, '当前状态不允许该操作'))
    await vm.onRegenerate(preview.statements[2])
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '只有「有异议」的结算单能重出单')
  })

  it('登记付款（F/S）：payTime 必填 → #83；导出文件名 结算明细_{景区}_{月份}.xlsx', async () => {
    const wrapper = mount('FINANCE')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.openPay(preview.statements[1])
    Object.assign(vm.payForm, { payTime: '' })
    await vm.submitPay()
    expect(mockedPay).not.toHaveBeenCalled()
    Object.assign(vm.payForm, { payTime: '2026-12-20 10:00:00' })
    await vm.submitPay()
    expect(mockedPay).toHaveBeenCalledWith(2, { payTime: '2026-12-20 10:00:00', voucherUrl: undefined })
    expect(mockedConfirm).toHaveBeenCalled()
    await vm.onExport(preview.statements[0])
    expect(mockedExport).toHaveBeenCalledWith(1, `结算明细_娘子关景区_${vm.month}.xlsx`)
  })

  it('明细抽屉：#items 404 时提示「明细暂时拿不到」', async () => {
    mockedItems.mockRejectedValueOnce(new ApiError(404, '接口不存在'))
    const wrapper = mount('FINANCE')
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.openDetail(preview.statements[0])
    await flush()
    expect(wrapper.text()).toContain('明细暂时拿不到')
  })
})
