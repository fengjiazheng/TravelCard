import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { uuid } from '../uuid'
import { saveBlob, safeFilename, readBlobText } from '../download'
import { apiErrorCode, apiErrorMessage } from '../errors'
import { ApiError } from '../../api/http'
import { inviteCode, saveInviteCode, saveChannelInfo, channelInfo, unitNameOf, clearChannelSession } from '../session'

describe('uuid', () => {
  it('生成合法 v4 UUID', () => {
    expect(uuid()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  })
})

describe('session', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => localStorage.clear())

  it('saveInviteCode / inviteCode', () => {
    saveInviteCode(' YQGH001 ')
    expect(inviteCode()).toBe('YQGH001')
    expect(localStorage.getItem('yq.channel.inviteCode')).toBe('YQGH001')
  })
  it('channelInfo 存取；解析失败返回空对象', () => {
    saveChannelInfo({ channelName: '阳泉市总工会', contactName: '李*' })
    expect(channelInfo()).toMatchObject({ channelName: '阳泉市总工会', contactName: '李*' })
    localStorage.setItem('yq.channel.info', '{bad json')
    expect(channelInfo()).toEqual({})
  })
  it('unitNameOf：channelName 优先，缺失用 unitName', () => {
    expect(unitNameOf({ channelName: 'A', unitName: 'B' })).toBe('A')
    expect(unitNameOf({ unitName: 'B' })).toBe('B')
    expect(unitNameOf(null)).toBe('')
  })
  it('clearChannelSession 清 token 与 info，保留邀请码', () => {
    saveInviteCode('YQGH001')
    localStorage.setItem('yq.channel.token', 'tok')
    saveChannelInfo({ channelName: 'x' })
    clearChannelSession()
    expect(localStorage.getItem('yq.channel.token')).toBeNull()
    expect(localStorage.getItem('yq.channel.info')).toBeNull()
    expect(inviteCode()).toBe('YQGH001')
  })
})

describe('errors', () => {
  it('ApiError → code / msg；9001 用统一文案；非 ApiError 兜底', () => {
    expect(apiErrorCode(new ApiError(2003, '验证码错误'))).toBe(2003)
    expect(apiErrorMessage(new ApiError(2003, '验证码错误'))).toBe('验证码错误')
    expect(apiErrorMessage(new ApiError(9001, '系统繁忙'))).toBe('系统繁忙，请稍后重试')
    expect(apiErrorMessage(new Error('boom'))).toBe('boom')
    expect(apiErrorMessage('str', '兜底')).toBe('兜底')
    expect(apiErrorCode('x')).toBeUndefined()
  })
})

describe('download', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('safeFilename', () => {
    expect(safeFilename('GH20261126/001:x')).toBe('GH20261126_001_x')
  })

  it('saveBlob：createObjectURL + <a download> + click + revokeObjectURL', () => {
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
    const blob = new Blob(['hello'], { type: 'text/plain' }) as Blob & { text?: () => Promise<string> }
    await expect(readBlobText(blob)).resolves.toBe('hello')
  })
})
