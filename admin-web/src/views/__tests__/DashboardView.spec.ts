import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/dashboard', () => ({ fetchDashboard: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), success: vi.fn(), error: vi.fn(), info: vi.fn(), showApiError: vi.fn(), confirmBox: vi.fn() }))

import { fetchDashboard } from '../../api/dashboard'
import { saveAdminSession } from '../../utils/session'
import DashboardView from '../DashboardView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchDashboard)

/** 后端 #50 的真实形状：verifyRate 是百分数，待办是 {type, title, count, link} */
const data = {
  kpi: { soldCards: 26480, verifyRate: 60.2, monthVerify: 2650, pendingStatements: 6 },
  channelProgress: [
    { channelType: 1, target: 20000, actual: 20000 },
    { channelType: 2, target: 7000, actual: 5200 },
    { channelType: 3, channelName: '学生卡', target: 3000, actual: 1280 },
  ],
  todos: [
    { type: 'student_verify', title: '待审学生证', count: 12, link: '/holders/verify?verifyStatus=0' },
    { type: 'paid_not_opened', title: '已支付未开卡', count: 0, link: '/orders?todo=paid-not-opened' },
    { type: 'cap_confirm', title: '待财务确认核减的结算单', count: 6, link: '/settle?status=0' },
    { type: 'unknown_thing', title: '未知待办', count: 3 },
  ],
  merchantRank: [
    { merchantId: 1, merchantName: '娘子关景区', tier: 'A', verifyCount: 812, unitPrice: '25.00', countAmount: '20300.00', adjustAmount: '0.00', capDeduction: '-3860.00', payableAmount: '16440.00' },
  ],
}

type TodoRow = { key: string; name: string; count: number; target: { path: string; query: Record<string, string> } | null }
type VM = { month: string; load: () => Promise<void>; goTodo: (t: TodoRow) => void; todos: TodoRow[] }

describe('DashboardView（B1 工作台）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedFetch.mockReset()
  })
  afterEach(cleanUp)

  it('指标横条、渠道进度、待办（有名字有数量）、景区核销排行；缺字段不崩', async () => {
    mockedFetch.mockResolvedValue(data)
    const wrapper = mountPage(DashboardView, { routerMock: createRouterMock({ path: '/dashboard' }) })
    await flush()
    const text = wrapper.text()
    expect(mockedFetch).toHaveBeenCalled()
    expect(text).toContain('26,480')
    expect(text).toContain('60.2%')
    expect(text).toContain('2,650')
    expect(text).toContain('待出结算单')
    const progress = wrapper.findAll('.progress-row').map((r) => r.text())
    expect(progress[0]).toContain('20,000 / 20,000')
    expect(progress[0]).toContain('100%')
    expect(progress[2]).toContain('学生卡')
    expect(progress[2]).toContain('1,280 / 3,000')
    // 待办每行都有真实名字与数量
    const todoRows = wrapper.findAll('.todo-row').map((r) => r.text())
    expect(todoRows[0]).toContain('待审学生证')
    expect(todoRows[0]).toContain('12')
    expect(todoRows[0]).toContain('去处理')
    expect(todoRows[1]).toContain('已支付未开卡')
    expect(todoRows[2]).toContain('待财务确认核减的结算单')
    // 数量为 0 或没有去向的待办不给「去处理」
    expect(todoRows[1]).not.toContain('去处理')
    expect(todoRows[3]).not.toContain('去处理')
    expect(text).toContain('娘子关景区')
    expect(text).toContain('¥16,440.00')
    expect(text).toContain('−¥3,860.00')

    cleanUp()
    mockedFetch.mockResolvedValue({ kpi: {}, todos: [{ count: 1 }], merchantRank: [{ merchantName: '冠山' }] })
    const w2 = mountPage(DashboardView)
    await flush()
    expect(w2.text()).toContain('—')
    expect(w2.text()).toContain('冠山')
  })

  it('待办按 type / link 解析去向；goTodo 跳到对应页面', async () => {
    mockedFetch.mockResolvedValue(data)
    const rm = createRouterMock({ path: '/dashboard' })
    const wrapper = mountPage(DashboardView, { routerMock: rm })
    await flush()
    const vm = wrapper.vm as unknown as VM
    expect(vm.todos[0].target).toEqual({ path: '/holders/verify', query: { verifyStatus: '0' } })
    expect(vm.todos[1].target).toEqual({ path: '/orders', query: { todo: 'paid-not-opened' } })
    expect(vm.todos[2].target).toEqual({ path: '/settle', query: { status: '0' } })
    expect(vm.todos[3].target).toBeNull()
    vm.goTodo(vm.todos[0])
    expect(rm.push).toHaveBeenLastCalledWith({ path: '/holders/verify', query: { verifyStatus: '0' } })
    rm.push.mockClear()
    vm.goTodo(vm.todos[3])
    expect(rm.push).not.toHaveBeenCalled()

    // 接口缺 title / link 时按 type 兜底
    cleanUp()
    mockedFetch.mockResolvedValue({ todos: [{ type: 'abnormal_holder', count: 2 }, { type: 'objection', count: 1 }] } as never)
    const w2 = mountPage(DashboardView, { routerMock: rm })
    await flush()
    const vm2 = w2.vm as unknown as VM
    expect(vm2.todos[0].name).toBe('异常实名待处理')
    expect(vm2.todos[0].target).toEqual({ path: '/holders/verify', query: { tab: 'abnormal' } })
    expect(vm2.todos[1].target).toEqual({ path: '/settle', query: { status: '4' } })
  })

  it('月份选择器变化时按 month 重新请求', async () => {
    mockedFetch.mockResolvedValue(data)
    const wrapper = mountPage(DashboardView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.month = '2026-10'
    await vm.load()
    expect(mockedFetch).toHaveBeenLastCalledWith('2026-10')
  })
})
