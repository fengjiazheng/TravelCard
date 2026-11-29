import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/auth', () => ({ changePassword: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({ ...(await importOriginal<typeof import('../../utils/feedback')>()), toast: vi.fn() }))

import { ApiError } from '../../api/http'
import { TOKEN_KEY } from '../../api/http'
import { changePassword } from '../../api/auth'
import { toast } from '../../utils/feedback'
import { saveSession } from '../../utils/session'
import ChangePasswordView from '../ChangePasswordView.vue'
import { cleanUp, createRouterMock, flush, mountView, setInput, submitForm, text } from '../../test/helpers'

const mockedChange = vi.mocked(changePassword)
const mockedToast = vi.mocked(toast)

function mountWithSession() {
  saveSession({ token: 'tok', merchantName: '娘子关景区', role: 1, realName: '张师傅', mustChangePwd: true })
  const rm = createRouterMock({ path: '/change-password' })
  return { rm, wrapper: mountView(ChangePasswordView, { routerMock: rm }) }
}

describe('ChangePasswordView（V1a）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedChange.mockReset()
    mockedToast.mockReset()
  })
  afterEach(cleanUp)

  it('未登录直接进改密页 → 回登录页', async () => {
    const rm = createRouterMock({ path: '/change-password' })
    mountView(ChangePasswordView, { routerMock: rm })
    await flush()
    expect(rm.replace).toHaveBeenCalledWith('/login')
  })

  it('两次不一致 / 弱密码 被前端拦截', async () => {
    mountWithSession()
    await setInput('#new-password', 'abcd1234')
    await setInput('#confirm-password', 'abcd12345')
    await submitForm('form')
    expect(text()).toContain('两次输入的密码不一致')

    await setInput('#confirm-password', 'abcd1234')
    await setInput('#new-password', '12345678')
    await submitForm('form')
    expect(text()).toContain('须同时包含字母和数字')
    expect(mockedChange).not.toHaveBeenCalled()
  })

  it('成功：清登录态、toast、回登录页', async () => {
    mockedChange.mockResolvedValueOnce(true)
    const { rm } = mountWithSession()
    await setInput('#new-password', 'abcd1234')
    await setInput('#confirm-password', 'abcd1234')
    await submitForm('form')
    expect(mockedChange).toHaveBeenCalledWith('abcd1234')
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull()
    expect(mockedToast).toHaveBeenCalledWith('密码已修改，请重新登录')
    expect(rm.replace).toHaveBeenCalledWith('/login')
  })

  it('1001 展示后端 msg', async () => {
    mockedChange.mockRejectedValueOnce(new ApiError(1001, '新密码不能与初始密码相同'))
    mountWithSession()
    await setInput('#new-password', 'abcd1234')
    await setInput('#confirm-password', 'abcd1234')
    await submitForm('form')
    expect(text()).toContain('新密码不能与初始密码相同')
    expect(localStorage.getItem(TOKEN_KEY)).toBe('tok')
  })
})
