import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
}))

import { saveSession } from '../../utils/session'
import { clearResult, setResult, type VerifyOutcome } from '../../store/verify-flow'
import { speak } from '../../utils/voice'
import ResultView from '../ResultView.vue'
import { cleanUp, click, createRouterMock, flush, mountView, text } from '../../test/helpers'

vi.mock('../../utils/voice', () => ({ speak: vi.fn() }))

const mockedSpeak = vi.mocked(speak)

const success: VerifyOutcome = {
  ok: true,
  data: { recordId: 88123, holderMask: '张*', cardNoTail: '1234', merchantName: '娘子关景区', verifyTime: '2026-11-26 09:12:33', verifyCount: 3 },
  pending: {
    cardNo: 'YQ2600001234',
    dynamicCode: 'K7M2-9XQA-3BFD',
    verifyType: 1,
    requestId: 'r',
    card: { holderMask: '张*', cardNoTail: '1234', status: 1, benefit: { text: '免首道门票', limitPerDay: 1 }, expireDate: '2027-11-09' },
  },
}

describe('ResultView（V4 / V4b）', () => {
  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedSpeak.mockReset()
    clearResult()
  })
  afterEach(cleanUp)

  it('没有结果数据：回首页', async () => {
    const rm = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm })
    await flush()
    expect(rm.replace).toHaveBeenCalledWith('/')
  })

  it('成功态：大勾 + 核销成功 + 四行明细，语音播报，不含金额符号和结算说明', async () => {
    setResult(success)
    const rm = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm })
    await flush()
    const t = text()
    expect(t).toContain('核销成功')
    expect(t).toContain('张*')
    expect(t).toContain('1234')
    expect(t).toContain('娘子关景区')
    expect(t).toContain('免首道门票')
    expect(t).toContain('2026-11-26 09:12')
    expect(t).toContain('2 秒后回到扫码')
    expect(t).not.toContain('¥')
    expect(t).not.toContain('核销失败')
    expect(t).not.toContain('对账')
    expect(mockedSpeak).toHaveBeenCalledWith('核销成功')
  })

  it('成功态：2 秒后自动回首页；「继续扫码」立即回首页', async () => {
    vi.useFakeTimers()
    setResult(success)
    const rm = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm })
    await flush()
    expect(rm.replace).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1999)
    expect(rm.replace).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    await flush()
    expect(rm.replace).toHaveBeenCalledWith('/')
    expect(getCleared()).toBe(true)

    cleanUp()
    setResult(success)
    const rm2 = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm2 })
    await flush()
    const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.includes('继续扫码')) as HTMLButtonElement
    btn.click()
    await flush()
    expect(rm2.replace).toHaveBeenCalledWith('/')
  })

  it('失败态：红叉 + 核销失败 + 原因 + 下一步（不给检票员看错误码）+ 可展开的其他原因，不自动返回', async () => {
    vi.useFakeTimers()
    setResult({ ok: false, code: 3007, msg: '今日已在本景区核销过（09:12）' })
    const rm = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm })
    await flush()
    const t = text()
    expect(t).toContain('核销失败')
    expect(t).toContain('今日已在本景区核销过')
    expect(t).toContain('今日已在本景区核销过（09:12）') // 接口 msg 里多出来的细节
    expect(t).not.toContain('错误码')
    expect(t).toContain('同卡同景区每天只能核销 1 次')
    expect(t).toContain('其他常见原因')
    // 折叠列表默认收起，点开才看到别的情形
    expect(t).not.toContain('动态码过期')
    const toggle = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.includes('其他常见原因')) as HTMLButtonElement
    toggle.click()
    await flush()
    expect(text()).toContain('动态码过期')
    expect(t).toContain('重新扫码')
    expect(mockedSpeak).toHaveBeenCalledWith('核销失败')
    vi.advanceTimersByTime(5000)
    await flush()
    expect(rm.replace).not.toHaveBeenCalled()
    expect(rm.push).not.toHaveBeenCalled()
  })

  it('失败态：3003 显示续费指引；4003 显示补差价 / 退款指引', async () => {
    setResult({ ok: false, code: 3003, msg: '该卡已过有效期（2027-11-09）' })
    mountView(ResultView)
    await flush()
    expect(text()).toContain('续费')
    cleanUp()
    setResult({ ok: false, code: 4003, msg: '学生证审核未通过' })
    mountView(ResultView)
    await flush()
    expect(text()).toContain('补差价或退款')
  })

  it('失败态「查看当日记录」→ /records', async () => {
    setResult({ ok: false, code: 3007, msg: '今日已在本景区核销过' })
    const rm = createRouterMock({ path: '/result' })
    mountView(ResultView, { routerMock: rm })
    await flush()
    await click('.btn-ghost')
    expect(rm.push).toHaveBeenCalledWith('/records')
  })

  it('网络异常码不会显示为「核销失败」', async () => {
    setResult({ ok: false, code: -2, msg: '网络异常，请记录卡号后 4 位与时间' })
    mountView(ResultView)
    await flush()
    expect(text()).toContain('网络异常')
    expect(text()).not.toContain('核销失败')
    expect(text()).toContain('纸质登记表')
  })
})

function getCleared(): boolean {
  return sessionStorage.getItem('yq.verify.result') === null
}
