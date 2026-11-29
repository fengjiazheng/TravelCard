import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

import { get, post } from '../http'
import { changePassword, login } from '../auth'

const mockedPost = vi.mocked(post)
const mockedGet = vi.mocked(get)

describe('api/auth', () => {
  beforeEach(() => {
    mockedPost.mockReset()
    mockedGet.mockReset()
  })

  it('login → POST /verify/login {account, password}', async () => {
    mockedPost.mockResolvedValue({ token: 't', role: 1 })
    await expect(login('nzguest01', 'secret123')).resolves.toEqual({ token: 't', role: 1 })
    expect(mockedPost).toHaveBeenCalledWith('/verify/login', { account: 'nzguest01', password: 'secret123' })
  })

  it('changePassword → POST /verify/password {newPassword}', async () => {
    mockedPost.mockResolvedValue(true)
    await changePassword('abcd1234')
    expect(mockedPost).toHaveBeenCalledWith('/verify/password', { newPassword: 'abcd1234' })
  })
})
