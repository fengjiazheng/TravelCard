import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/auth', () => ({ login: vi.fn(), fetchMe: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), success: vi.fn(), error: vi.fn(), info: vi.fn(), showApiError: vi.fn(), confirmBox: vi.fn() }))

import { ApiError } from '../../api/http'
import { login } from '../../api/auth'
import LoginView from '../LoginView.vue'
import { cleanUp, createRouterMock, flush, flushDebounced, mountPage } from '../../test/dom-stubs'

const mockedLogin = vi.mocked(login)

function fill(wrapper: ReturnType<typeof mountPage>, account: string, password: string): void {
  const inputs = wrapper.findAll('input')
  ;(inputs[0].element as HTMLInputElement).value = account
  inputs[0].trigger('input')
  ;(inputs[1].element as HTMLInputElement).value = password
  inputs[1].trigger('input')
}

describe('LoginView（后台登录）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedLogin.mockReset()
  })
  afterEach(cleanUp)

  it('空表单：前端拦截', async () => {
    const wrapper = mountPage(LoginView, { routerMock: createRouterMock({ path: '/login' }) })
    await wrapper.find('form').trigger('submit')
    await flushDebounced()
    expect(wrapper.text()).toContain('请输入账号')
    expect(wrapper.text()).toContain('请输入密码')
    expect(mockedLogin).not.toHaveBeenCalled()
  })

  it('成功：写 token / roleCode / name 三个 key，并跳 redirect', async () => {
    mockedLogin.mockResolvedValueOnce({ token: 'tok', adminId: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR' })
    const rm = createRouterMock({ path: '/login', query: { redirect: '/orders' } })
    const wrapper = mountPage(LoginView, { routerMock: rm })
    fill(wrapper, 'ops01', 'yqcard123')
    await wrapper.find('form').trigger('submit')
    await flush()
    expect(mockedLogin).toHaveBeenCalledWith('ops01', 'yqcard123')
    expect(localStorage.getItem('yq.admin.token')).toBe('tok')
    expect(localStorage.getItem('yq.admin.roleCode')).toBe('OPERATOR')
    expect(localStorage.getItem('yq.admin.name')).toBe('王*')
    expect(rm.replace).toHaveBeenCalledWith('/orders')
  })

  it('默认跳首页；失败展示 msg（2005 → 账号或密码错误）', async () => {
    mockedLogin.mockRejectedValueOnce(new ApiError(2005, '账号或密码错误'))
    const rm = createRouterMock({ path: '/login' })
    const wrapper = mountPage(LoginView, { routerMock: rm })
    fill(wrapper, 'ops01', 'wrongpass')
    await wrapper.find('form').trigger('submit')
    await flush()
    expect(wrapper.text()).toContain('账号或密码错误')
    expect(localStorage.getItem('yq.admin.token')).toBeNull()

    cleanUp()
    mockedLogin.mockResolvedValueOnce({ token: 'tok2', roleCode: 'FINANCE', name: '陈*' })
    const rm2 = createRouterMock({ path: '/login' })
    const w2 = mountPage(LoginView, { routerMock: rm2 })
    fill(w2, 'fin01', 'yqcard123')
    await w2.find('form').trigger('submit')
    await flush()
    expect(rm2.replace).toHaveBeenCalledWith('/')
    expect(localStorage.getItem('yq.admin.roleCode')).toBe('FINANCE')
  })

  it('1001 展示后端 msg', async () => {
    mockedLogin.mockRejectedValueOnce(new ApiError(1001, '账号与密码必填'))
    const wrapper = mountPage(LoginView, { routerMock: createRouterMock({ path: '/login' }) })
    fill(wrapper, '', 'x')
    await wrapper.find('form').trigger('submit')
    await flush()
    // 空账号被前端拦截；填上账号后再提交由后端报错
    fill(wrapper, 'ops01', 'x')
    await wrapper.find('form').trigger('submit')
    await flush()
    expect(wrapper.text()).toContain('账号与密码必填')
  })
})
