import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verify', () => ({ submitVerify: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
  networkDialog: vi.fn(),
  busyToast: vi.fn(),
  loading: vi.fn(),
  hideLoading: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { submitVerify, type VerifyCard } from '../../api/verify'
import { busyToast, networkDialog, toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import { clearResult, getPending, getResult, setPending, type PendingVerify } from '../../store/verify-flow'
import ConfirmView from '../ConfirmView.vue'
import { cleanUp, click, createRouterMock, flush, mountView, text } from '../../test/helpers'

const mockedSubmit = vi.mocked(submitVerify)
const mockedNetwork = vi.mocked(networkDialog)
const mockedBusy = vi.mocked(busyToast)
const mockedToast = vi.mocked(toast)

const card: VerifyCard = {
  holderMask: '张*',
  cardNoTail: '1234',
  status: 1,
  expireDate: '2027-11-09',
  benefit: { text: '免首道门票', limitPerDay: 1 },
  verifiedToday: false,
  lastVerifyTime: null,
  remainThisYear: null,
}

function pending(overrides: Partial<PendingVerify> = {}): PendingVerify {
  return { cardNo: 'YQ2600001234', dynamicCode: 'K7M2-9XQA-3BFD', verifyType: 1, requestId: '11111111-1111-4111-8111-111111111111', card, ...overrides }
}

describe('ConfirmView（V3 核对持卡人）', () => {
  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1, realName: '张师傅' })
    mockedSubmit.mockReset()
    mockedNetwork.mockReset().mockResolvedValue(undefined)
    mockedBusy.mockReset()
    mockedToast.mockReset()
    clearResult()
  })
  afterEach(cleanUp)

  it('没有待确认的卡（刷新 / 直接打开）：回首页，不白屏', async () => {
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    expect(rm.replace).toHaveBeenCalledWith('/')
    expect(mockedToast).toHaveBeenCalledWith('请先扫码或手输卡号')
  })

  it('渲染脱敏姓名、卡号后 4 位、校验方式、权益；年度剩余次数有值才显示', async () => {
    setPending(pending())
    mountView(ConfirmView)
    await flush()
    const t = text()
    expect(t).toContain('张')
    expect(t).toContain('张*')
    expect(t).toContain('1234')
    expect(t).toContain('动态码校验通过')
    expect(t).toContain('免首道门票，每日 1 次')
    expect(t).toContain('2027-11-09')
    expect(t).toContain('未核销')
    expect(t).toContain('确认核销')
    expect(t).toContain('请核对姓名与游客本人一致')
    // remainThisYear=null（不限次）不显示这一行
    expect(t).not.toContain('年度剩余')
    expect(t).not.toContain('不限')
    expect(t).not.toContain('¥')
    clearResult()

    cleanUp()
    setPending(pending({ card: { ...card, remainThisYear: 3 } }))
    mountView(ConfirmView)
    await flush()
    expect(text()).toContain('年度剩余')
    expect(text()).toContain('剩余 3 次')
    clearResult()
  })

  it('手输查卡：校验方式显示「手输查卡」，提交时不带 dynamicCode', async () => {
    setPending(pending({ verifyType: 2, dynamicCode: undefined }))
    let resolve!: (v: { recordId: number }) => void
    mockedSubmit.mockReturnValueOnce(new Promise((r) => (resolve = r)))
    mountView(ConfirmView)
    await flush()
    expect(text()).toContain('手输查卡')
    await click('.btn-primary')
    expect(mockedSubmit).toHaveBeenCalledWith({
      cardNo: 'YQ2600001234',
      dynamicCode: null,
      verifyType: 2,
      requestId: '11111111-1111-4111-8111-111111111111',
    })
    resolve({ recordId: 1 })
    clearResult()
  })

  it('点击「确认核销」后按钮立即禁用直到返回；成功进结果页并带上返回数据', async () => {
    setPending(pending())
    let resolve!: (v: { recordId: number; holderMask: string; cardNoTail: string; merchantName: string; verifyTime: string; verifyCount: number }) => void
    mockedSubmit.mockReturnValueOnce(new Promise((r) => (resolve = r)))
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    await click('.btn-primary')
    const btn = document.querySelector('.btn-primary') as HTMLButtonElement
    expect(btn.disabled).toBe(true)
    expect(mockedSubmit).toHaveBeenCalledTimes(1)
    expect(mockedSubmit).toHaveBeenCalledWith({
      cardNo: 'YQ2600001234',
      dynamicCode: 'K7M2-9XQA-3BFD',
      verifyType: 1,
      requestId: '11111111-1111-4111-8111-111111111111',
    })
    await click('.btn-primary')
    expect(mockedSubmit).toHaveBeenCalledTimes(1)
    resolve({ recordId: 88123, holderMask: '张*', cardNoTail: '1234', merchantName: '娘子关景区', verifyTime: '2026-11-26 09:12:33', verifyCount: 3 })
    await flush()
    expect(rm.replace).toHaveBeenCalledWith('/result')
    expect(getResult()).toMatchObject({ ok: true, data: { recordId: 88123, verifyCount: 3 } })
    expect(getPending()).toBeNull()
    clearResult()
  })

  it('3007 今日已核销：进失败页，带 code / msg', async () => {
    setPending(pending())
    mockedSubmit.mockRejectedValueOnce(new ApiError(3007, '今日已在本景区核销过（09:12）'))
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    await click('.btn-primary')
    expect(rm.replace).toHaveBeenCalledWith('/result')
    expect(getResult()).toMatchObject({ ok: false, code: 3007, msg: '今日已在本景区核销过（09:12）' })
    expect((document.querySelector('.btn-primary') as HTMLButtonElement).disabled).toBe(false)
    clearResult()
  })

  it('请求超时：弹「网络异常」弹窗后回首页，不进失败页、不写失败结果', async () => {
    setPending(pending())
    mockedSubmit.mockRejectedValueOnce(new ApiError(-2, '网络异常，请记录卡号后 4 位与时间'))
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    await click('.btn-primary')
    await flush()
    expect(mockedNetwork).toHaveBeenCalledTimes(1)
    expect(rm.replace).toHaveBeenCalledWith('/')
    expect(rm.replace).not.toHaveBeenCalledWith('/result')
    expect(getResult()).toBeNull()
    expect(text()).not.toContain('核销失败')
    clearResult()
  })

  it('2004：置改密标记并跳改密页；9001：提示系统繁忙并留在本页', async () => {
    setPending(pending())
    mockedSubmit.mockRejectedValueOnce(new ApiError(2004, '请先修改初始密码'))
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    await click('.btn-primary')
    expect(localStorage.getItem('yq.verify.mustChangePwd')).toBe('1')
    expect(rm.push).toHaveBeenCalledWith('/change-password')

    cleanUp()
    localStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    setPending(pending())
    mockedSubmit.mockRejectedValueOnce(new ApiError(9001, '系统繁忙'))
    const rm2 = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm2 })
    await flush()
    await click('.btn-primary')
    expect(mockedBusy).toHaveBeenCalledTimes(1)
    expect(rm2.replace).not.toHaveBeenCalled()
    expect(text()).toContain('确认核销')
    clearResult()
  })

  it('取消：清掉待确认状态并回首页', async () => {
    setPending(pending())
    const rm = createRouterMock({ path: '/confirm' })
    mountView(ConfirmView, { routerMock: rm })
    await flush()
    await click('.btn-ghost')
    expect(rm.replace).toHaveBeenCalledWith('/')
    expect(getPending()).toBeNull()
    clearResult()
  })
})
