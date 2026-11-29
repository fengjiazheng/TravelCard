import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/card', () => ({ fetchCards: vi.fn(), cardAction: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { cardAction, fetchCards } from '../../api/card'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import { isValidIdCard, isValidMobile } from '../../utils/trade'
import CardsView from '../CardsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchCards)
const mockedAction = vi.mocked(cardAction)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const rows = [
  { cardId: 12, cardNoTail: '1234', channelType: 2, holderMask: '张*', status: 1, startDate: '2026-11-10', expireDate: '2027-11-09', verifyCount: 3, version: 2 },
  { cardId: 13, cardNoTail: '1231', channelType: 3, holderMask: '王*', status: 3, startDate: '2026-10-28', expireDate: '2027-10-27', verifyCount: 0 },
]

type VM = {
  load: () => Promise<void>
  open: (row: (typeof rows)[number], action: 'freeze' | 'unfreeze' | 'extend' | 'reissue' | 'rebind') => void
  submit: () => Promise<void>
  form: Record<string, any>
  filters: Record<string, unknown>
}

const ID_OK = '11010519491231002X'

describe('CardsView（B4 卡管理）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedFetch.mockReset().mockResolvedValue({ list: rows, total: 2, pageNo: 1, pageSize: 20, kpi: { active: 20224, pendingRealname: 6160, frozen: 12, refunded: 84 } })
    mockedAction.mockReset().mockResolvedValue({ ok: true, newStatus: 3 })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('列表只显示后 4 位 + 状态筛选标签带数量；筛选参数透传', async () => {
    const wrapper = mountPage(CardsView, { routerMock: createRouterMock({ path: '/cards' }) })
    await flush()
    const text = wrapper.text()
    expect(text).toContain('…1234')
    expect(text).not.toContain('YQ2600001234')
    expect(text).toContain('20,224')
    expect(text).toContain('已冻结')
    // 状态说明类小字已删除
    expect(text).not.toContain('本期不提供')
    expect(text).not.toContain('乐观锁')
    const tabs = wrapper.findAll('.filter-tab').map((t) => t.text())
    expect(tabs[0]).toMatch(/全部\s*2/)
    expect(tabs[1]).toMatch(/有效\s*20,224/)
    expect(tabs[2]).toMatch(/待实名\s*6,160/)
    const vm = wrapper.vm as unknown as VM
    Object.assign(vm.filters, { cardNo: 'YQ2600001234', status: 1, channelType: 2, range: ['2026-11-01 00:00:00', '2026-11-30 23:59:59'] })
    await vm.load()
    expect(mockedFetch.mock.calls.at(-1)?.[0]).toMatchObject({ cardNo: 'YQ2600001234', status: 1, channelType: 2, startDateFrom: '2026-11-01 00:00:00', startDateTo: '2026-11-30 23:59:59' })
  })

  it('冻结：原因必填 → #65 {action, reason, version}', async () => {
    const wrapper = mountPage(CardsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.open(rows[0], 'freeze')
    await flush()
    await vm.submit()
    expect(mockedAction).not.toHaveBeenCalled()
    Object.assign(vm.form, { reason: '投诉' })
    await vm.submit()
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedAction).toHaveBeenCalledWith(12, { action: 'freeze', days: undefined, reason: '投诉', newHolder: undefined, version: 2 })
    expect(mockedSuccess).toHaveBeenCalledWith('冻结成功')
  })

  it('选「其他」时须填写具体原因', async () => {
    const wrapper = mountPage(CardsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.open(rows[0], 'freeze')
    Object.assign(vm.form, { reason: '其他', reasonOther: '  ' })
    await vm.submit()
    expect(mockedAction).not.toHaveBeenCalled()
    Object.assign(vm.form, { reasonOther: '风控复核' })
    await vm.submit()
    expect(mockedAction).toHaveBeenCalledWith(12, expect.objectContaining({ reason: '风控复核' }))
  })

  it('延期：天数 1~365', async () => {
    const wrapper = mountPage(CardsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.open(rows[0], 'extend')
    Object.assign(vm.form, { days: 400, reason: '投诉' })
    await vm.submit()
    expect(mockedAction).not.toHaveBeenCalled()
    Object.assign(vm.form, { days: 30 })
    await vm.submit()
    expect(mockedAction).toHaveBeenCalledWith(12, expect.objectContaining({ action: 'extend', days: 30, reason: '投诉' }))
  })

  it('换绑：姓名 / 身份证 / 手机号格式校验；4001 提示「同一证件最多 2 张卡」', async () => {
    const wrapper = mountPage(CardsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(isValidIdCard(ID_OK)).toBe(true)
    expect(isValidIdCard('110105194912310021')).toBe(false)
    expect(isValidMobile('13800005678')).toBe(true)
    vm.open(rows[0], 'rebind')
    Object.assign(vm.form, { newHolder: { realName: '张', idCardNo: '123', mobile: 'abc' } })
    await vm.submit()
    expect(mockedAction).not.toHaveBeenCalled()
    Object.assign(vm.form, { newHolder: { realName: '李四', idCardNo: ID_OK.toLowerCase(), mobile: '13800005678' } })
    mockedAction.mockRejectedValueOnce(new ApiError(4001, '同一证件最多 2 张卡'))
    await vm.submit()
    expect(mockedAction).toHaveBeenCalledWith(12, expect.objectContaining({ action: 'rebind', newHolder: { realName: '李四', idCardNo: ID_OK, mobile: '13800005678' }, version: 2 }))
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '同一证件最多 2 张卡')
  })

  it('version 缺失时传 0；1001 版本冲突提示刷新', async () => {
    const wrapper = mountPage(CardsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.open(rows[1], 'unfreeze')
    Object.assign(vm.form, { reason: '其他', reasonOther: '已核实' })
    expect(vm.form.version).toBe(0)
    mockedAction.mockRejectedValueOnce(new ApiError(1001, '版本冲突'))
    mockedFetch.mockClear()
    await vm.submit()
    expect(mockedAction).toHaveBeenCalledWith(13, expect.objectContaining({ version: 0 }))
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '这张卡刚被别人改过，请刷新后重试')
    expect(mockedFetch).toHaveBeenCalledTimes(1)
  })

  it('财务看不到卡操作按钮', async () => {
    saveAdminSession({ token: 't', roleCode: 'FINANCE' })
    const wrapper = mountPage(CardsView)
    await flush()
    expect(wrapper.text()).not.toContain('换绑')
  })
})
