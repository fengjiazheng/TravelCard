import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verify', () => ({ fetchStats: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), toast: vi.fn() }))

import { fetchStats } from '../../api/verify'
import { saveSession } from '../../utils/session'
import StatsView from '../StatsView.vue'
import { cleanUp, mountView, flush, text } from '../../test/helpers'

const mockedStats = vi.mocked(fetchStats)

describe('StatsView（V6 统计）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedStats.mockReset()
  })
  afterEach(cleanUp)

  it('显示今日 / 本月核销次数与「核销失败怎么办」清单：情形在左、提示在右，不带错误码和培训说明', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedStats.mockResolvedValueOnce({ todayCount: 41, todayCancelled: 1, monthCount: 812 })
    mountView(StatsView)
    await flush()
    const t = text()
    expect(t).toContain('41')
    expect(t).toContain('812')
    expect(t).toContain('核销失败怎么办')
    expect(t).toContain('码已过期，请让游客刷新后重试')
    expect(t).toContain('该卡已冻结，请联系客服')
    expect(t).toContain('网络异常，请记录卡号后 4 位与时间')
    expect(t).not.toContain('3006')
    expect(t).not.toContain('3 分钟')
    expect(t).not.toContain('A4')
    expect(t).not.toContain('¥')
  })
})
