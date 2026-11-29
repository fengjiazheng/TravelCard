import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verify', () => ({ fetchCardByCode: vi.fn(), fetchCardByNo: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
  networkDialog: vi.fn(),
  busyToast: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { fetchCardByNo } from '../../api/verify'
import { networkDialog } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import { getPending, getResult } from '../../store/verify-flow'
import ManualView from '../ManualView.vue'
import { cleanUp, createRouterMock, mountView, setInput, submitForm, text } from '../../test/helpers'

const mockedByNo = vi.mocked(fetchCardByNo)
const mockedNetwork = vi.mocked(networkDialog)

describe('ManualView（V2a 手输卡号）', () => {
  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
    saveSession({ token: 't', merchantName: '娘子关景区', role: 1 })
    mockedByNo.mockReset()
    mockedNetwork.mockReset().mockResolvedValue(undefined)
  })
  afterEach(cleanUp)

  it('输入自动转大写、去空格', async () => {
    mountView(ManualView)
    await setInput('#card-no', 'yq26 0000 1234')
    expect((document.querySelector('#card-no') as HTMLInputElement).value).toBe('YQ2600001234')
  })

  it('格式不对：前端拦截，不调接口', async () => {
    mountView(ManualView)
    await setInput('#card-no', 'YQ26000012')
    await submitForm('form')
    expect(text()).toContain('卡号有误')
    expect(mockedByNo).not.toHaveBeenCalled()
  })

  it('格式正确 → GET /verify/card/by-no → 进 /confirm（手输查卡）', async () => {
    mockedByNo.mockResolvedValueOnce({ holderMask: '张*', cardNoTail: '1234', status: 1 })
    const rm = createRouterMock()
    mountView(ManualView, { routerMock: rm })
    await setInput('#card-no', 'yq2600001234')
    await submitForm('form')
    expect(mockedByNo).toHaveBeenCalledWith('YQ2600001234')
    expect(rm.push).toHaveBeenCalledWith('/confirm')
    expect(getPending()).toMatchObject({ cardNo: 'YQ2600001234', verifyType: 2, dynamicCode: undefined })
  })

  it('3001 卡不存在：留在本页提示「卡号有误，请核对」', async () => {
    mockedByNo.mockRejectedValueOnce(new ApiError(3001, '卡号有误，请核对'))
    const rm = createRouterMock()
    mountView(ManualView, { routerMock: rm })
    await setInput('#card-no', 'YQ2600009999')
    await submitForm('form')
    expect(text()).toContain('卡号有误，请核对')
    expect(rm.push).not.toHaveBeenCalled()
    expect(getResult()).toBeNull()
  })

  it('3003 卡过期：进失败页', async () => {
    mockedByNo.mockRejectedValueOnce(new ApiError(3003, '该卡已过有效期（2027-11-09）'))
    const rm = createRouterMock()
    mountView(ManualView, { routerMock: rm })
    await setInput('#card-no', 'YQ2600001234')
    await submitForm('form')
    expect(rm.push).toHaveBeenCalledWith('/result')
    expect(getResult()).toMatchObject({ ok: false, code: 3003 })
  })

  it('超时：弹网络异常，不进失败页', async () => {
    mockedByNo.mockRejectedValueOnce(new ApiError(-2, '网络异常，请记录卡号后 4 位与时间'))
    const rm = createRouterMock()
    mountView(ManualView, { routerMock: rm })
    await setInput('#card-no', 'YQ2600001234')
    await submitForm('form')
    expect(mockedNetwork).toHaveBeenCalledTimes(1)
    expect(rm.push).not.toHaveBeenCalledWith('/result')
  })
})
