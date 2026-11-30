import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const JWEIXIN_SRC = 'https://res.wx.qq.com/open/js/jweixin-1.6.0.js'
const BRIDGE_READY = 'WeixinJSBridgeReady'

/** loadJweixin 有模块级缓存：每个用例重新加载模块 */
async function loadFresh(): Promise<typeof import('../miniprogram')> {
  vi.resetModules()
  return import('../miniprogram')
}

function injectedScript(): HTMLScriptElement | undefined {
  return Array.from(document.head.querySelectorAll('script')).find((s) => s.src === JWEIXIN_SRC) as
    | HTMLScriptElement
    | undefined
}

function injectedCount(): number {
  return document.head.querySelectorAll(`script[src="${JWEIXIN_SRC}"]`).length
}

/** 等几拍微任务（resolve 之后的 then / await 链不止一拍） */
async function flushMicrotasks(times = 6): Promise<void> {
  for (let i = 0; i < times; i++) await Promise.resolve()
}

afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('utils/miniprogram · isInMiniprogram', () => {
  beforeEach(() => {
    delete window.__wxjs_environment
  })

  it('window.__wxjs_environment === "miniprogram" 时为 true', async () => {
    const { isInMiniprogram } = await loadFresh()
    expect(isInMiniprogram()).toBe(false)
    window.__wxjs_environment = 'miniprogram'
    expect(isInMiniprogram()).toBe(true)
  })

  it('其它取值（微信内置浏览器直接打开）为 false', async () => {
    const { isInMiniprogram } = await loadFresh()
    window.__wxjs_environment = 'browser'
    expect(isInMiniprogram()).toBe(false)
  })
})

describe('utils/miniprogram · whenMiniprogramEnv', () => {
  beforeEach(() => {
    delete window.__wxjs_environment
  })

  it('已在小程序里立刻 resolve true，不加载任何外部脚本', async () => {
    window.__wxjs_environment = 'miniprogram'
    const { whenMiniprogramEnv } = await loadFresh()
    await expect(whenMiniprogramEnv()).resolves.toBe(true)
    expect(injectedCount()).toBe(0)
  })

  it('变量还没有时监听一次 WeixinJSBridgeReady：触发且在小程序里 → true，并移除监听', async () => {
    const add = vi.spyOn(document, 'addEventListener')
    const remove = vi.spyOn(document, 'removeEventListener')
    const { whenMiniprogramEnv } = await loadFresh()
    const pending = whenMiniprogramEnv()
    expect(add).toHaveBeenCalledWith(BRIDGE_READY, expect.any(Function), false)
    // 模拟微信：Bridge 就绪时才注入 __wxjs_environment
    window.__wxjs_environment = 'miniprogram'
    document.dispatchEvent(new Event(BRIDGE_READY))
    await expect(pending).resolves.toBe(true)
    expect(remove).toHaveBeenCalledWith(BRIDGE_READY, expect.any(Function))
    expect(injectedCount()).toBe(0)
  })

  it('Bridge 就绪但不是小程序（微信内置浏览器）→ false', async () => {
    const { whenMiniprogramEnv } = await loadFresh()
    const pending = whenMiniprogramEnv()
    document.dispatchEvent(new Event(BRIDGE_READY))
    await expect(pending).resolves.toBe(false)
  })

  it('不在微信里：300ms 后 resolve false', async () => {
    const { whenMiniprogramEnv } = await loadFresh()
    vi.useFakeTimers()
    let settled: boolean | null = null
    whenMiniprogramEnv().then((value) => {
      settled = value
    })
    await flushMicrotasks()
    vi.advanceTimersByTime(299)
    expect(settled).toBeNull()
    vi.advanceTimersByTime(1)
    await flushMicrotasks()
    expect(settled).toBe(false)
  })
})

describe('utils/miniprogram · backToMiniprogram', () => {
  beforeEach(() => {
    delete window.__wxjs_environment
    delete window.wx
    document.head.querySelectorAll('script').forEach((s) => s.remove())
  })
  afterEach(() => {
    delete window.wx
    document.head.querySelectorAll('script').forEach((s) => s.remove())
  })

  it('往 document.head 插入 jweixin 的 script，加载后调用 wx.miniProgram.navigateBack', async () => {
    const { backToMiniprogram } = await loadFresh()
    const navigateBack = vi.fn()
    let settled: boolean | null = null
    const pending = backToMiniprogram().then((value) => {
      settled = value
    })
    const script = injectedScript()
    expect(script).toBeDefined()
    expect(script?.async).toBe(true)
    expect(settled).toBeNull()
    expect(navigateBack).not.toHaveBeenCalled()

    // 模拟脚本加载完成：window.wx 出现
    window.wx = { miniProgram: { navigateBack } }
    script?.dispatchEvent(new Event('load'))
    await pending
    expect(navigateBack).toHaveBeenCalledTimes(1)
    expect(settled).toBe(true)

    // SDK 已在：再点一次直接调用，不再注入
    await expect(backToMiniprogram()).resolves.toBe(true)
    expect(navigateBack).toHaveBeenCalledTimes(2)
    expect(injectedCount()).toBe(1)
  })

  it('script 加载失败（触发 onerror）resolve false，不抛错；之后再点会重试', async () => {
    const { backToMiniprogram } = await loadFresh()
    const pending = backToMiniprogram()
    const script = injectedScript()
    expect(script).toBeDefined()
    script?.dispatchEvent(new Event('error'))
    await expect(pending).resolves.toBe(false)

    const retry = backToMiniprogram()
    expect(injectedCount()).toBe(2)
    const second = Array.from(document.head.querySelectorAll(`script[src="${JWEIXIN_SRC}"]`))[1] as HTMLScriptElement
    const navigateBack = vi.fn()
    window.wx = { miniProgram: { navigateBack } }
    second.dispatchEvent(new Event('load'))
    await expect(retry).resolves.toBe(true)
    expect(navigateBack).toHaveBeenCalledTimes(1)
  })

  it('加载完成但 window.wx 不存在 → false', async () => {
    const { backToMiniprogram } = await loadFresh()
    const pending = backToMiniprogram()
    injectedScript()?.dispatchEvent(new Event('load'))
    await expect(pending).resolves.toBe(false)
  })

  it('加载完成但 wx.miniProgram.navigateBack 不是函数 → false', async () => {
    const { backToMiniprogram } = await loadFresh()
    const pending = backToMiniprogram()
    window.wx = {}
    injectedScript()?.dispatchEvent(new Event('load'))
    await expect(pending).resolves.toBe(false)
  })

  it('一直不加载（弱网）：5 秒后 resolve false，不抛错', async () => {
    const { backToMiniprogram } = await loadFresh()
    vi.useFakeTimers()
    let settled: boolean | null = null
    backToMiniprogram().then((value) => {
      settled = value
    })
    await flushMicrotasks()
    vi.advanceTimersByTime(4999)
    expect(settled).toBeNull()
    vi.advanceTimersByTime(1)
    await flushMicrotasks()
    expect(settled).toBe(false)
  })
})
