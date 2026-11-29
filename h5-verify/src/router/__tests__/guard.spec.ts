import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { router } from '../index'
import { saveSession } from '../../utils/session'

// 路由守卫（真实 router + jsdom 的 history）
describe('router guard', () => {
  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
  })
  afterEach(() => {
    localStorage.clear()
    sessionStorage.clear()
  })

  it('未登录访问受保护页面 → /login?redirect=…', async () => {
    await router.push('/records')
    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe('/records')
  })

  it('已登录且未改密访问登录页 → 首页；mustChangePwd 时其它页面一律去改密页', async () => {
    saveSession({ token: 't', role: 1 })
    await router.push('/login')
    expect(router.currentRoute.value.path).toBe('/')
    saveSession({ token: 't', role: 1, mustChangePwd: true })
    await router.push('/records')
    expect(router.currentRoute.value.path).toBe('/change-password')
  })

  it('结算对账只有景区管理员（role=2）可进，检票员回首页', async () => {
    saveSession({ token: 't', role: 1 })
    await router.push('/settle')
    expect(router.currentRoute.value.path).toBe('/')
    await router.push('/settle/3')
    expect(router.currentRoute.value.path).toBe('/')
    saveSession({ token: 't', role: 2 })
    await router.push('/settle')
    expect(router.currentRoute.value.path).toBe('/settle')
  })

  it('未登录直接进改密页 → 登录页', async () => {
    await router.push('/change-password')
    expect(router.currentRoute.value.path).toBe('/login')
  })
})
