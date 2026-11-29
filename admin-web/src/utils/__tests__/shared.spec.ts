import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { ADMIN_ROLE_KEY, hasRole, currentRole } from '../roles'
import { clearAdminSession, saveAdminSession } from '../session'
import { apiErrorCode, apiErrorMessage } from '../errors'
import { ApiError } from '../../api/http'
import { addDays, formatDate, formatMonth, formatDateTimeFull, nextMarch31, rangeToDateTime, fileStamp } from '../date'
import { readBlobText, safeFilename, saveBlob } from '../download'
import { uuid } from '../uuid'

describe('roles', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => localStorage.clear())

  it('SUPER_ADMIN 恒真；无角色为假；其它角色按列表', () => {
    localStorage.setItem(ADMIN_ROLE_KEY, 'SUPER_ADMIN')
    expect(currentRole()).toBe('SUPER_ADMIN')
    expect(hasRole('OPERATOR', 'FINANCE')).toBe(true)
    expect(hasRole()).toBe(true)
    localStorage.removeItem(ADMIN_ROLE_KEY)
    expect(hasRole('OPERATOR')).toBe(false)
    localStorage.setItem(ADMIN_ROLE_KEY, 'FINANCE')
    expect(hasRole('OPERATOR')).toBe(false)
    expect(hasRole('FINANCE', 'OPERATOR')).toBe(true)
    localStorage.setItem(ADMIN_ROLE_KEY, 'GHOST')
    expect(currentRole()).toBeNull()
    expect(hasRole('GHOST' as never)).toBe(false)
  })
})

describe('session', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => localStorage.clear())

  it('saveAdminSession 写三个 key；clearAdminSession 清掉', () => {
    saveAdminSession({ token: 'tok', roleCode: 'FINANCE', name: '陈*' })
    expect(localStorage.getItem('yq.admin.token')).toBe('tok')
    expect(localStorage.getItem('yq.admin.roleCode')).toBe('FINANCE')
    expect(localStorage.getItem('yq.admin.name')).toBe('陈*')
    clearAdminSession()
    expect(localStorage.getItem('yq.admin.token')).toBeNull()
    expect(localStorage.getItem('yq.admin.roleCode')).toBeNull()
    expect(localStorage.getItem('yq.admin.name')).toBeNull()
  })
})

describe('errors', () => {
  it('ApiError → code / msg；9001 用统一文案；非 ApiError 兜底', () => {
    const e = new ApiError(1001, '阶梯区间重叠')
    expect(apiErrorCode(e)).toBe(1001)
    expect(apiErrorMessage(e)).toBe('阶梯区间重叠')
    expect(apiErrorMessage(new ApiError(9001, '系统繁忙'))).toBe('系统繁忙，请稍后重试')
    expect(apiErrorMessage(new Error('boom'))).toBe('boom')
    expect(apiErrorMessage('str', '兜底')).toBe('兜底')
    expect(apiErrorCode(new Error('x'))).toBeUndefined()
  })
})

describe('date', () => {
  const d = new Date('2026-11-27T09:05:07')
  it('formatDate / formatMonth / formatDateTimeFull / fileStamp / nextMarch31 / addDays', () => {
    expect(formatDate(d)).toBe('2026-11-27')
    expect(formatMonth(d)).toBe('2026-11')
    expect(formatDateTimeFull(d)).toBe('2026-11-27 09:05:07')
    expect(fileStamp(d)).toBe('202611270905')
    expect(nextMarch31(d)).toBe('2027-03-31')
    expect(formatDate(addDays(d, -30))).toBe('2026-10-28')
  })
  it('rangeToDateTime：Date 数组 / 字符串 / 时间戳 / 空', () => {
    expect(rangeToDateTime([new Date('2026-11-26T00:00:00'), new Date('2026-11-27T23:59:59')])).toEqual({ startTime: '2026-11-26 00:00:00', endTime: '2026-11-27 23:59:59' })
    expect(rangeToDateTime(['2026-11-26 00:00:00', '2026-11-27 23:59:59'])).toEqual({ startTime: '2026-11-26 00:00:00', endTime: '2026-11-27 23:59:59' })
    expect(rangeToDateTime([d.getTime(), d.getTime()])).toEqual({ startTime: '2026-11-27 09:05:07', endTime: '2026-11-27 09:05:07' })
    expect(rangeToDateTime(null)).toEqual({})
    expect(rangeToDateTime([null, null])).toEqual({})
  })
})

describe('download', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('safeFilename', () => {
    expect(safeFilename('娘子关/景区:2026-11')).toBe('娘子关_景区_2026-11')
  })

  it('saveBlob：createObjectURL + a.download + click + revokeObjectURL', () => {
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    saveBlob(new Blob(['x']), 'a.xlsx')
    expect(createObjectURL).toHaveBeenCalledTimes(1)
    expect(click).toHaveBeenCalledTimes(1)
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:mock')
    expect(document.querySelector('a')).toBeNull()
  })

  it('readBlobText：Blob.text() 不可用时退回 FileReader', async () => {
    const blob = new Blob(['{"code":2002}'], { type: 'application/json' }) as Blob & { text?: () => Promise<string> }
    expect(typeof blob.text).toBe('undefined') // jsdom
    await expect(readBlobText(blob)).resolves.toBe('{"code":2002}')
  })
})

describe('uuid', () => {
  it('生成合法 v4 UUID', () => {
    expect(uuid()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
})
