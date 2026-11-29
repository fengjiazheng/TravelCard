import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/auth', () => ({ login: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), toast: vi.fn() }))

import { ApiError } from '../../api/http'
import { MUST_CHANGE_PWD_KEY, TOKEN_KEY, VERIFY_INFO_KEY } from '../../api/http'
import { login } from '../../api/auth'
import LoginView from '../LoginView.vue'
import { click, cleanUp, createRouterMock, flush, mountView, setInput, submitForm, text } from '../../test/helpers'

const mockedLogin = vi.mocked(login)

describe('LoginView（V1）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedLogin.mockReset()
  })
  afterEach(cleanUp)

  it('空表单 / 格式不对：前端拦截并提示', async () => {
    mountView(LoginView)
    await submitForm('form')
    expect(text()).toContain('账号为 4~20 位字母或数字')
    expect(text()).toContain('密码为 8~20 位')
    expect(mockedLogin).not.toHaveBeenCalled()
    await setInput('#account', 'ab')
    await setInput('#password', '12345678')
    await submitForm('form')
    expect(text()).toContain('账号为 4~20 位字母或数字')
    expect(mockedLogin).not.toHaveBeenCalled()
  })

  it('登录成功：写 token / mustChangePwd / info，并跳 redirect', async () => {
    mockedLogin.mockResolvedValue({ token: 'tok', merchantId: 1, merchantName: '娘子关景区', role: 1, realName: '张师傅', mustChangePwd: false })
    const rm = createRouterMock({ path: '/login', query: { redirect: '/records' } })
    mountView(LoginView, { routerMock: rm })
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'secret123')
    await submitForm('form')
    expect(mockedLogin).toHaveBeenCalledWith('nzguest01', 'secret123')
    expect(localStorage.getItem(TOKEN_KEY)).toBe('tok')
    expect(localStorage.getItem(MUST_CHANGE_PWD_KEY)).toBe('0')
    expect(JSON.parse(localStorage.getItem(VERIFY_INFO_KEY) ?? '{}')).toMatchObject({ merchantName: '娘子关景区', role: 1 })
    expect(rm.replace).toHaveBeenCalledWith('/records')
  })

  it('默认跳首页；mustChangePwd=true 跳改密页', async () => {
    mockedLogin.mockResolvedValueOnce({ token: 'tok', mustChangePwd: false })
    const rm = createRouterMock()
    mountView(LoginView, { routerMock: rm })
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'secret123')
    await submitForm('form')
    expect(rm.replace).toHaveBeenCalledWith('/')

    cleanUp()
    mockedLogin.mockResolvedValueOnce({ token: 'tok2', mustChangePwd: true })
    const rm2 = createRouterMock()
    mountView(LoginView, { routerMock: rm2 })
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'secret123')
    await submitForm('form')
    expect(localStorage.getItem(MUST_CHANGE_PWD_KEY)).toBe('1')
    expect(rm2.replace).toHaveBeenCalledWith('/change-password')
  })

  it('2005 统一提示「账号或密码错误」；带锁定信息的 msg 直接展示；2002 提示停用', async () => {
    mockedLogin.mockRejectedValueOnce(new ApiError(2005, '账号或密码错误'))
    mountView(LoginView)
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'wrongpass1')
    await submitForm('form')
    expect(text()).toContain('账号或密码错误')

    cleanUp()
    mockedLogin.mockRejectedValueOnce(new ApiError(2005, '账号已锁定，请 10 分钟后再试'))
    mountView(LoginView)
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'wrongpass1')
    await submitForm('form')
    expect(text()).toContain('账号已锁定，请 10 分钟后再试')

    cleanUp()
    mockedLogin.mockRejectedValueOnce(new ApiError(2002, '无权限'))
    mountView(LoginView)
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'secret123')
    await submitForm('form')
    expect(text()).toContain('账号已停用，请联系运营')
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull()
  })

  it('提交中按钮禁用，防连点', async () => {
    let resolve!: (v: { token: string }) => void
    mockedLogin.mockReturnValueOnce(new Promise((r) => (resolve = r)))
    mountView(LoginView)
    await setInput('#account', 'nzguest01')
    await setInput('#password', 'secret123')
    await submitForm('form')
    expect((document.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true)
    await click('button[type=submit]')
    expect(mockedLogin).toHaveBeenCalledTimes(1)
    resolve({ token: 'tok' })
    await flush()
    expect((document.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(false)
  })
})
