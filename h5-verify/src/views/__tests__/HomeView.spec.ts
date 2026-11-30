import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verify', () => ({ fetchStats: vi.fn(), fetchCardByCode: vi.fn(), fetchCardByNo: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
  networkDialog: vi.fn(),
  busyToast: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { fetchCardByCode, fetchStats } from '../../api/verify'
import { confirmDialog, networkDialog, toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import { getPending, getResult } from '../../store/verify-flow'
import HomeView from '../HomeView.vue'
import { cleanUp, createRouterMock, flush, mountView, text } from '../../test/helpers'

const mockedStats = vi.mocked(fetchStats)
const mockedByCode = vi.mocked(fetchCardByCode)
const mockedConfirm = vi.mocked(confirmDialog)
const mockedNetwork = vi.mocked(networkDialog)
const mockedToast = vi.mocked(toast)

describe('HomeView（V2 核销首页）', () => {
  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
    mockedStats.mockReset()
    mockedByCode.mockReset()
    mockedConfirm.mockReset().mockResolvedValue(false)
    mockedNetwork.mockReset().mockResolvedValue(undefined)
    mockedToast.mockReset()
    mockedStats.mockResolvedValue({ todayCount: 41, todayCancelled: 1, monthCount: 812 })
  })
  afterEach(cleanUp)

  it('渲染景区名、检票员姓名与角色、今日概览（只有次数，不含金额），没有说明性小字', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1, realName: '张师傅' })
    mountView(HomeView)
    await flush()
    const t = text()
    expect(t).toContain('娘子关景区')
    expect(t).toContain('张师傅')
    expect(t).toContain('检票员')
    expect(t).toContain('41')
    expect(t).toContain('812')
    expect(t).toContain('扫码核销')
    expect(t).toContain('手输卡号')
    expect(t).toContain('游客手机没信号时用')
    expect(t).not.toContain('¥')
    expect(t).not.toContain('断网')
    expect(t).not.toContain('操作只有两步')
  })

  it('role=1 不显示结算对账；role=2 显示', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mountView(HomeView)
    await flush()
    expect(text()).not.toContain('结算对账')
    cleanUp()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 2 })
    mountView(HomeView)
    await flush()
    expect(text()).toContain('结算对账')
  })

  it('浏览器打不开摄像头（jsdom 没有 getUserMedia）：点「扫码核销」提示并引导手输', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    const rm = createRouterMock()
    mountView(HomeView, { routerMock: rm })
    await flush()
    const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.includes('扫码核销')) as HTMLButtonElement
    btn.click()
    await flush()
    expect(mockedConfirm).toHaveBeenCalledWith('无法扫码', expect.stringContaining('当前浏览器不支持扫码'), '手输卡号', '关闭')
    expect(rm.push).not.toHaveBeenCalled()
    mockedConfirm.mockResolvedValueOnce(true)
    btn.click()
    await flush()
    expect(rm.push).toHaveBeenCalledWith('/manual')
  })

  it('识别到二维码 → parseQrPayload → GET /verify/card → 进 /confirm 并保存待确认的卡', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedByCode.mockResolvedValueOnce({ holderMask: '张*', cardNoTail: '1234', status: 1 })
    const rm = createRouterMock()
    const wrapper = mountView(HomeView, { routerMock: rm })
    await flush()
    wrapper.vm.onDecoded('yq2600001234|K7M2-9XQA-3BFD')
    await flush()
    expect(mockedByCode).toHaveBeenCalledWith('YQ2600001234', 'K7M2-9XQA-3BFD')
    expect(rm.push).toHaveBeenCalledWith('/confirm')
    expect(getPending()).toMatchObject({ cardNo: 'YQ2600001234', dynamicCode: 'K7M2-9XQA-3BFD', verifyType: 1 })
    expect(getPending()?.requestId).toMatch(/^[0-9a-f-]{36}$/)
  })

  it('识别到的不是动态码格式：toast 提示，不调接口', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    const wrapper = mountView(HomeView)
    await flush()
    wrapper.vm.onDecoded('https://example.com/ticket/123')
    await flush()
    expect(mockedToast).toHaveBeenCalledWith('二维码无法识别，请扫描游客的动态码')
    expect(mockedByCode).not.toHaveBeenCalled()
  })

  it('查卡超时：弹「网络异常」而不是失败页，不进 /result', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedByCode.mockRejectedValueOnce(new ApiError(-2, '网络异常，请记录卡号后 4 位与时间'))
    const rm = createRouterMock()
    const wrapper = mountView(HomeView, { routerMock: rm })
    await flush()
    wrapper.vm.onDecoded('YQ2600001234|K7M2-9XQA-3BFD')
    await flush()
    expect(mockedNetwork).toHaveBeenCalledTimes(1)
    expect(rm.push).not.toHaveBeenCalledWith('/result')
    expect(getResult()).toBeNull()
    expect(text()).not.toContain('核销失败')
  })

  it('查卡返回 3003：进失败页并带上 code / msg', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedByCode.mockRejectedValueOnce(new ApiError(3003, '该卡已过有效期（2027-11-09）'))
    const rm = createRouterMock()
    const wrapper = mountView(HomeView, { routerMock: rm })
    await flush()
    wrapper.vm.onDecoded('YQ2600001234|K7M2-9XQA-3BFD')
    await flush()
    expect(rm.push).toHaveBeenCalledWith('/result')
    expect(getResult()).toMatchObject({ ok: false, code: 3003, msg: '该卡已过有效期（2027-11-09）' })
  })

  it('查卡返回 2004：置改密标记并跳改密页', async () => {
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedByCode.mockRejectedValueOnce(new ApiError(2004, '请先修改初始密码'))
    const rm = createRouterMock()
    const wrapper = mountView(HomeView, { routerMock: rm })
    await flush()
    wrapper.vm.onDecoded('YQ2600001234|K7M2-9XQA-3BFD')
    await flush()
    expect(localStorage.getItem('yq.verify.mustChangePwd')).toBe('1')
    expect(rm.push).toHaveBeenCalledWith('/change-password')
  })
})
