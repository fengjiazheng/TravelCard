import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/adminUser', () => ({ fetchAdminUsers: vi.fn(), saveAdminUser: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { fetchAdminUsers, saveAdminUser } from '../../api/adminUser'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import { ROLE_MATRIX } from '../../utils/trade'
import UsersView from '../UsersView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedFetch = vi.mocked(fetchAdminUsers)
const mockedSave = vi.mocked(saveAdminUser)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const rows = [
  { id: 1, name: '刘*', account: 'admin', roleCode: 'SUPER_ADMIN', status: 1, lastLoginTime: '2026-11-26 08:50:00' },
  { id: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR', status: 1, lastLoginTime: null },
]

describe('UsersView（B12 账号与权限）', () => {
  beforeEach(() => {
    localStorage.clear()
    saveAdminSession({ token: 't', roleCode: 'SUPER_ADMIN', name: 'admin' })
    mockedFetch.mockReset().mockResolvedValue({ list: rows, total: 2, pageNo: 1, pageSize: 20 })
    mockedSave.mockReset().mockResolvedValue(true)
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('渲染角色权限矩阵与账号列表；显示三个角色名', async () => {
    const wrapper = mountPage(UsersView, { routerMock: createRouterMock({ path: '/users' }) })
    await flush()
    const text = wrapper.text()
    expect(mockedFetch).toHaveBeenCalledWith({ pageNo: 1, pageSize: 20 })
    for (const row of ROLE_MATRIX) expect(text).toContain(row.point)
    expect(text).toContain('超级管理员')
    expect(text).toContain('运营专员')
    expect(text).toContain('ops01')
    expect(text).toContain('2026-11-26 08:50')
    expect(text).not.toContain('本期文档没有接口') // 说明类小字已删除
    expect(wrapper.findAll('button').some((b) => b.text().includes('重置密码'))).toBe(false)
  })

  it('新增：提交体 {name, account, roleCode, status}', async () => {
    const wrapper = mountPage(UsersView, { routerMock: createRouterMock({ path: '/users' }) })
    await flush()
    wrapper.vm.openCreate()
    await flush()
    Object.assign(wrapper.vm.form, { name: '陈*', account: 'fin01', roleCode: 'FINANCE', status: 1 })
    await wrapper.vm.save()
    await flush()
    expect(mockedSave).toHaveBeenCalledWith({ id: undefined, name: '陈*', account: 'fin01', roleCode: 'FINANCE', status: 1 })
    expect(mockedSuccess).toHaveBeenCalledWith('账号已创建')
  })

  it('编辑（含停用）：二次确认后提交 id + status', async () => {
    const wrapper = mountPage(UsersView, { routerMock: createRouterMock({ path: '/users' }) })
    await flush()
    wrapper.vm.openEdit(rows[1])
    await flush()
    Object.assign(wrapper.vm.form, { status: 0 })
    await wrapper.vm.save()
    await flush()
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedSave).toHaveBeenCalledWith({ id: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR', status: 0 })
  })

  it('停用按钮：二次确认 → 保存 status=0；取消则不提交', async () => {
    const wrapper = mountPage(UsersView, { routerMock: createRouterMock({ path: '/users' }) })
    await flush()
    await wrapper.vm.toggleStatus(rows[1])
    expect(mockedConfirm).toHaveBeenCalledTimes(1)
    expect(mockedSave).toHaveBeenCalledWith({ id: 2, name: '王*', account: 'ops01', roleCode: 'OPERATOR', status: 0 })
    mockedConfirm.mockResolvedValueOnce(false)
    mockedSave.mockClear()
    await wrapper.vm.toggleStatus(rows[1])
    expect(mockedSave).not.toHaveBeenCalled()
  })

  it('1001 账号重复：展示后端 msg', async () => {
    mockedSave.mockRejectedValueOnce(new ApiError(1001, '账号重复'))
    const wrapper = mountPage(UsersView, { routerMock: createRouterMock({ path: '/users' }) })
    await flush()
    wrapper.vm.openCreate()
    await flush()
    Object.assign(wrapper.vm.form, { name: 'x', account: 'ops01', roleCode: 'OPERATOR', status: 1 })
    await wrapper.vm.save()
    await flush()
    expect(mockedError).toHaveBeenCalledWith(expect.anything(), '保存失败')
  })
})
