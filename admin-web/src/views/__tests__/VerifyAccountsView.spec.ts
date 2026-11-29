import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/verifyAccount', () => ({ fetchVerifyAccounts: vi.fn(), createVerifyAccount: vi.fn(), verifyAccountAction: vi.fn() }))
vi.mock('../../api/merchant', () => ({ fetchMerchants: vi.fn(), createMerchant: vi.fn(), updateMerchant: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { createVerifyAccount, fetchVerifyAccounts, verifyAccountAction } from '../../api/verifyAccount'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import VerifyAccountsView from '../VerifyAccountsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchVerifyAccounts)
const mockedCreate = vi.mocked(createVerifyAccount)
const mockedAction = vi.mocked(verifyAccountAction)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const rows = [
  { id: 1, account: 'nzguest01', realName: '张师傅', merchantId: 1, merchantName: '娘子关景区', role: 1, status: 1, pwdChanged: true, lastLoginTime: '2026-11-26 09:38:00' },
  { id: 2, account: 'gsguest01', realName: '赵师傅', merchantId: 4, merchantName: '固关长城', role: 2, status: 0, pwdChanged: false },
]

type VM = {
  load: () => Promise<void>
  openCreate: () => void
  submit: () => Promise<void>
  resetPwd: (r: { id: number; account: string }) => Promise<void>
  toggle: (r: { id: number; account: string; status?: number }) => Promise<void>
  copyPassword: () => Promise<void>
  form: Record<string, unknown>
  pwdVisible: boolean
  pwdText: string
}

describe('VerifyAccountsView（B7 核销员管理）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    mockedFetch.mockReset().mockResolvedValue({ list: rows, total: 2, pageNo: 1, pageSize: 20 })
    mockedCreate.mockReset().mockResolvedValue({ id: 3, initialPassword: 'Ab12Cd34' })
    mockedAction.mockReset().mockResolvedValue({ initialPassword: 'Xy98Zw76' })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('列表渲染：角色 / 状态 / 是否已改初始密码 / 最近登录', async () => {
    const wrapper = mountPage(VerifyAccountsView, { routerMock: createRouterMock({ path: '/verify-accounts' }) })
    await flush()
    const text = wrapper.text()
    expect(text).toContain('nzguest01')
    expect(text).toContain('检票员')
    expect(text).toContain('景区管理员')
    expect(text).toContain('已改')
    expect(text).toContain('未改')
    expect(text).toContain('2026-11-26 09:38')
  })

  it('新增：账号 4~20 位字母数字等校验；成功后初始密码只显示一次', async () => {
    const wrapper = mountPage(VerifyAccountsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.openCreate()
    await flush()
    Object.assign(vm.form, { account: 'ab', realName: '', merchantId: '', role: 1 })
    await vm.submit()
    expect(mockedCreate).not.toHaveBeenCalled()
    Object.assign(vm.form, { account: 'csguest01', realName: '王师傅', merchantId: 2, role: 1 })
    await vm.submit()
    await flush()
    expect(mockedCreate).toHaveBeenCalledWith({ account: 'csguest01', realName: '王师傅', merchantId: 2, role: 1 })
    expect(vm.pwdVisible).toBe(true)
    expect(vm.pwdText).toBe('Ab12Cd34')
    expect(wrapper.text()).toContain('请当场交付本人，关闭后不再显示')
    expect(wrapper.findAll('.pwd-text')).toHaveLength(1)
    mockedCreate.mockRejectedValueOnce(new ApiError(1001, '账号重复'))
    vm.openCreate()
    Object.assign(vm.form, { account: 'csguest01', realName: '王师傅', merchantId: 2, role: 1 })
    await vm.submit()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '创建失败')
  })

  it('重置密码：二次确认 → 返回新的初始密码（只显示一次）', async () => {
    const wrapper = mountPage(VerifyAccountsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.resetPwd(rows[0])
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('重置'), '重置密码', expect.anything())
    expect(mockedAction).toHaveBeenCalledWith(1, 'reset_pwd')
    expect(vm.pwdText).toBe('Xy98Zw76')
    expect(vm.pwdVisible).toBe(true)
  })

  it('停用：二次确认「停用后立即无法登录」；取消则不提交', async () => {
    const wrapper = mountPage(VerifyAccountsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.toggle(rows[0])
    expect(mockedConfirm).toHaveBeenCalledWith(expect.stringContaining('停用后立即无法登录'), '停用账号', expect.anything())
    expect(mockedAction).toHaveBeenCalledWith(1, 'disable')
    expect(mockedSuccess).toHaveBeenCalledWith('已停用')
    mockedConfirm.mockResolvedValueOnce(false)
    mockedAction.mockClear()
    await vm.toggle(rows[0])
    expect(mockedAction).not.toHaveBeenCalled()
    await vm.toggle(rows[1])
    expect(mockedAction).toHaveBeenCalledWith(2, 'enable')
  })

  it('复制密码：clipboard 失败时不抛错', async () => {
    const wrapper = mountPage(VerifyAccountsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    vm.pwdText = 'Ab12Cd34'
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: vi.fn().mockRejectedValue(new Error('denied')) }, configurable: true })
    await expect(vm.copyPassword()).resolves.toBeUndefined()
  })
})
