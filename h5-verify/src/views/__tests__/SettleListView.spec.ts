import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/settle', () => ({ fetchStatements: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), toast: vi.fn() }))

import { ApiError } from '../../api/http'
import { fetchStatements } from '../../api/settle'
import { toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import SettleListView from '../SettleListView.vue'
import { cleanUp, click, createRouterMock, flush, mountView, text } from '../../test/helpers'

const mockedFetch = vi.mocked(fetchStatements)
const mockedToast = vi.mocked(toast)

describe('SettleListView（V7 结算单列表）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 2 })
    mockedFetch.mockReset()
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('渲染月份、有效核销次数、应结金额、状态、确认截止日', async () => {
    mockedFetch.mockResolvedValueOnce([
      { id: 1, settleMonth: '2026-11', verifyCount: 812, payableAmount: '16440.00', status: 1, confirmDeadline: '2026-12-10' },
      { id: 2, settleMonth: '2026-10', verifyCount: 790, payableAmount: '15900.00', status: 3, confirmDeadline: '2026-11-10' },
    ])
    mountView(SettleListView)
    await flush()
    const t = text()
    expect(t).toContain('2026-11')
    expect(t).toContain('812')
    expect(t).toContain('¥16,440.00')
    expect(t).toContain('待确认')
    expect(t).toContain('已付款')
    expect(t).toContain('2026-12-10')
  })

  it('点击进入详情 /settle/:id', async () => {
    mockedFetch.mockResolvedValueOnce([{ id: 7, settleMonth: '2026-11', verifyCount: 1, payableAmount: '1.00', status: 1 }])
    const rm = createRouterMock({ path: '/settle' })
    mountView(SettleListView, { routerMock: rm })
    await flush()
    await click('.stmt')
    expect(rm.push).toHaveBeenCalledWith('/settle/7')
  })

  it('2002 无权限：提示并返回', async () => {
    mockedFetch.mockRejectedValueOnce(new ApiError(2002, '检票员无权限'))
    const rm = createRouterMock({ path: '/settle' })
    mountView(SettleListView, { routerMock: rm })
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('检票员无权限')
    expect(rm.back).toHaveBeenCalled()
  })

  it('空列表：说清是什么没有', async () => {
    mockedFetch.mockResolvedValueOnce([])
    mountView(SettleListView)
    await flush()
    expect(text()).toContain('还没有结算单')
  })
})
