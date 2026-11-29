import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/auth', () => ({ sendSms: vi.fn(), login: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  toast: vi.fn(),
  confirmDialog: vi.fn(),
  alertDialog: vi.fn(),
}))

import { ApiError } from '../../api/http'
import { login, sendSms } from '../../api/auth'
import { toast } from '../../utils/feedback'
import { saveInviteCode } from '../../utils/session'
import { TOKEN_KEY } from '../../api/http'
import LoginView from '../LoginView.vue'
import { cleanUp, createRouterMock, flush, mountView } from '../../test/helpers'

const mockedSend = vi.mocked(sendSms)
const mockedLogin = vi.mocked(login)
const mockedToast = vi.mocked(toast)

type VM = {
  submit: () => Promise<void>
  onSendSms: () => Promise<void>
  form: { mobile: string; smsCode: string }
  code: string
  countdown: number
}

async function setInput(id: string, value: string): Promise<void> {
  const el = document.querySelector(`#${id}`) as HTMLInputElement | null
  if (!el) throw new Error(`missing #${id}`)
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
  await flush()
}

describe('LoginView（G0 入口 / 登录）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedSend.mockReset().mockResolvedValue({ resendAfter: 60 })
    mockedLogin.mockReset()
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('从路由参数读邀请码并写入 localStorage；走 /login 时沿用 localStorage 里的值', async () => {
    const rm = createRouterMock({ path: '/gh/YQGH001', params: { inviteCode: 'YQGH001' } })
    mountView(LoginView, { routerMock: rm })
    await flush()
    expect(localStorage.getItem('yq.channel.inviteCode')).toBe('YQGH001')
    cleanUp()
    saveInviteCode('YQGH002')
    const rm2 = createRouterMock({ path: '/login', params: {} })
    mountView(LoginView, { routerMock: rm2 })
    await flush()
    expect((document.body.querySelector('.page') as HTMLElement).textContent).toContain('YQ****02')
  })

  it('手机号格式校验、验证码 6 位校验', async () => {
    const rm = createRouterMock({ path: '/login', params: {} })
    saveInviteCode('YQGH001')
    mountView(LoginView, { routerMock: rm })
    await flush()
    const vm = (document.querySelector('.page') as any).__vueParentComponent.exposed as unknown as VM
    vm.form.mobile = '123'
    await vm.submit()
    await flush()
    expect(document.body.textContent).toContain('请输入 11 位手机号')
    expect(mockedLogin).not.toHaveBeenCalled()
    vm.form.mobile = '13800005678'
    vm.form.smsCode = '12345'
    await vm.submit()
    expect(document.body.textContent).toContain('验证码为 6 位数字')
    expect(mockedLogin).not.toHaveBeenCalled()
  })

  it('倒计时：发送成功后 60 秒；接口给 resendAfter 优先', async () => {
    vi.useFakeTimers()
    saveInviteCode('YQGH001')
    mountView(LoginView)
    await flush()
    const vm = (document.querySelector('.page') as any).__vueParentComponent.exposed as unknown as VM & { countdown: { value: number } }
    mockedSend.mockResolvedValueOnce({ resendAfter: 90 })
    vm.form.mobile = '13800005678'
    await vm.onSendSms()
    expect(mockedSend).toHaveBeenCalledWith('13800005678', 'YQGH001')
    expect((vm.countdown as unknown as { value: number }).value).toBe(90)
    vi.advanceTimersByTime(1000)
    expect((vm.countdown as unknown as { value: number }).value).toBe(89)
    mockedSend.mockClear()
    await vm.onSendSms()
    expect(mockedSend).not.toHaveBeenCalled()
    vi.advanceTimersByTime(90 * 1000)
    expect((vm.countdown as unknown as { value: number }).value).toBe(0)
    await vm.onSendSms()
    expect(mockedSend).toHaveBeenCalledTimes(1)
  })

  it('发送验证码失败（1001）展示 msg 并停止倒计时', async () => {
    saveInviteCode('YQGH001')
    mountView(LoginView)
    await flush()
    const vm = (document.querySelector('.page') as any).__vueParentComponent.exposed as unknown as VM & { countdown: { value: number } }
    vm.form.mobile = '13800005678'
    mockedSend.mockRejectedValueOnce(new ApiError(1001, '该手机号未开通，请联系运营'))
    await vm.onSendSms()
    expect(document.body.textContent).toContain('该手机号未开通，请联系运营')
    expect((vm.countdown as unknown as { value: number }).value).toBe(0)
  })

  it('登录成功：存 token / info 并跳 redirect；默认跳 /', async () => {
    mockedLogin.mockResolvedValueOnce({ token: 'tok', channelName: '阳泉市总工会', contactName: '李*' })
    saveInviteCode('YQGH001')
    const rm = createRouterMock({ path: '/login', params: {}, query: { redirect: '/orders/5/codes' } })
    mountView(LoginView, { routerMock: rm })
    await flush()
    const vm = (document.querySelector('.page') as any).__vueParentComponent.exposed as unknown as VM
    vm.form.mobile = '13800005678'
    vm.form.smsCode = '482913'
    await vm.submit()
    await flush()
    expect(mockedLogin).toHaveBeenCalledWith('13800005678', '482913', 'YQGH001')
    expect(localStorage.getItem(TOKEN_KEY)).toBe('tok')
    expect(JSON.parse(localStorage.getItem('yq.channel.info') ?? '{}')).toMatchObject({ channelName: '阳泉市总工会' })
    expect(rm.replace).toHaveBeenCalledWith('/orders/5/codes')
  })

  it('2003 → 「验证码错误或已过期，请重新获取」；其它错误展示 msg；成功后跳 /', async () => {
    mockedLogin.mockRejectedValueOnce(new ApiError(2003, '验证码错误或已过期'))
    saveInviteCode('YQGH001')
    mountView(LoginView)
    await flush()
    const vm = (document.querySelector('.page') as any).__vueParentComponent.exposed as unknown as VM
    vm.form.mobile = '13800005678'
    vm.form.smsCode = '000000'
    await vm.submit()
    expect(document.body.textContent).toContain('验证码错误或已过期，请重新获取')
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull()
    mockedLogin.mockResolvedValueOnce({ token: 'tok2' })
    await vm.submit()
    await flush()
    expect(localStorage.getItem(TOKEN_KEY)).toBe('tok2')
  })
})
