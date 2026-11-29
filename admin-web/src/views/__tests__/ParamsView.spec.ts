import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../../api/param', () => ({ fetchParams: vi.fn(), updateParam: vi.fn() }))
vi.mock('../../api/auditLog', () => ({ fetchAuditLogs: vi.fn() }))
vi.mock('../../utils/feedback', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../utils/feedback')>()),
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  showApiError: vi.fn((e: unknown, fallback?: string) => String((e as Error)?.message ?? fallback ?? '')),
  confirmBox: vi.fn(() => Promise.resolve(true)),
}))

import { ApiError } from '../../api/http'
import { fetchAuditLogs } from '../../api/auditLog'
import { fetchParams, updateParam } from '../../api/param'
import { confirmBox, showApiError, success } from '../../utils/feedback'
import { saveAdminSession } from '../../utils/session'
import ParamsView from '../ParamsView.vue'
import { cleanUp, createRouterMock, flush, mountPage } from '../../test/dom-stubs'

const mockedParams = vi.mocked(fetchParams)
const mockedUpdate = vi.mocked(updateParam)
const mockedLogs = vi.mocked(fetchAuditLogs)
const mockedConfirm = vi.mocked(confirmBox)
const mockedError = vi.mocked(showApiError)
const mockedSuccess = vi.mocked(success)

const params = [
  { paramKey: 'card.cap_amount', paramName: '单卡年度封顶', paramValue: '33.30', valueType: 'DECIMAL', minValue: '0', maxValue: '1000', description: '单卡年度封顶金额', updateByName: '陈*', updateTime: '2026-11-20 10:00:00' },
  { paramKey: 'verify.cancel_minutes', paramName: '撤销时限（分钟）', paramValue: '10', valueType: 'INT', minValue: '1', maxValue: '1440', description: '核销后可撤销的分钟数', updateByName: null, updateTime: null },
]
const logs = [
  { id: 1, operatorName: '陈*', action: 'statement_cap', targetType: 'settle_statement', targetId: 7, summary: '确认封顶核减', ip: '10.0.0.1', createTime: '2026-11-20 10:00:00', before: '{"capDeduction":"0"}', after: '{"capDeduction":"-3860.00"}' },
]

type VM = {
  loadLogs: () => Promise<void>
  openEdit: (p: { paramKey: string }) => void
  submitEdit: () => Promise<void>
  openDetail: (row: unknown) => void
  editForm: Record<string, any>
  editErrors: Record<string, string>
  prettyJson: (v: unknown) => string
}

describe('ParamsView（B11 全局参数与审计日志）', () => {
  beforeEach(() => {
    localStorage.clear()
    mockedParams.mockReset().mockResolvedValue(params)
    mockedUpdate.mockReset().mockResolvedValue(true)
    mockedLogs.mockReset().mockResolvedValue({ list: logs, total: 1, pageNo: 1, pageSize: 20 })
    mockedConfirm.mockReset().mockResolvedValue(true)
    mockedError.mockReset()
    mockedSuccess.mockReset()
  })
  afterEach(cleanUp)

  it('非超管：不显示编辑；审计日志无操作按钮（只有详情）', async () => {
    saveAdminSession({ token: 't', roleCode: 'OPERATOR' })
    const wrapper = mountPage(ParamsView, { routerMock: createRouterMock({ path: '/params' }) })
    await flush()
    expect(wrapper.findAll('button').some((b) => b.text().trim() === '编辑')).toBe(false)
    const vm = wrapper.vm as unknown as VM
    vm.openEdit(params[0])
    expect(vm.editForm.paramKey).toBe('')
    await vm.loadLogs()
    await flush()
    const buttons = wrapper.findAll('.el-table button').map((b) => b.text())
    expect(buttons).toContain('详情')
    expect(buttons.some((b) => /删除|编辑|导出/.test(b))).toBe(false)
  })

  it('超管：编辑需要超管密码，二次确认后提交 #94；2002 / 1001 文案', async () => {
    saveAdminSession({ token: 't', roleCode: 'SUPER_ADMIN' })
    const wrapper = mountPage(ParamsView)
    await flush()
    const text = wrapper.text()
    expect(text).toContain('card.cap_amount')
    expect(text).toContain('陈*')
    const vm = wrapper.vm as unknown as VM
    vm.openEdit(params[0])
    Object.assign(vm.editForm, { value: '40.00' })
    await vm.submitEdit()
    expect(mockedUpdate).not.toHaveBeenCalled() // 没填超管密码
    expect(vm.editErrors.superPassword).toBe('请输入超管密码')
    Object.assign(vm.editForm, { value: '2000', superPassword: 'pw' })
    await vm.submitEdit()
    expect(mockedUpdate).not.toHaveBeenCalled() // 超出范围
    expect(vm.editErrors.value).toContain('超出取值范围')
    Object.assign(vm.editForm, { value: '40.00' })
    await vm.submitEdit()
    expect(mockedConfirm).toHaveBeenCalled()
    expect(mockedUpdate).toHaveBeenCalledWith('card.cap_amount', { value: '40.00', superPassword: 'pw' })
    expect(mockedSuccess).toHaveBeenCalledWith('参数已修改')
    mockedUpdate.mockRejectedValueOnce(new ApiError(2002, '无权限'))
    await vm.submitEdit()
    expect(vm.editForm.superPassword).toBe('pw')
    expect(vm.editErrors.superPassword).toBe('只有超级管理员能修改参数，请确认密码')
    mockedUpdate.mockRejectedValueOnce(new ApiError(1001, '超出取值范围 0 ~ 1000'))
    await vm.submitEdit()
    expect(vm.editErrors.value).toBe('超出取值范围')
  })

  it('审计日志筛选与详情（变更前后 JSON 格式化）', async () => {
    saveAdminSession({ token: 't', roleCode: 'FINANCE' })
    const wrapper = mountPage(ParamsView)
    await flush()
    const vm = wrapper.vm as unknown as VM
    await vm.loadLogs()
    await flush()
    expect(mockedLogs).toHaveBeenCalledWith(expect.objectContaining({ pageNo: 1, pageSize: 20 }))
    expect(wrapper.text()).toContain('陈*')
    expect(wrapper.text()).toContain('确认封顶核减')
    vm.openDetail(logs[0])
    await flush()
    expect(wrapper.text()).toContain('变更前')
    expect(vm.prettyJson('{"a":1}')).toBe('{\n  "a": 1\n}')
    expect(vm.prettyJson(null)).toBe('—')
    expect(vm.prettyJson('not json')).toBe('not json')
  })
})
