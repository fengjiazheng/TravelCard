import { mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, reactive, type Component, type Plugin } from 'vue'
import { routerKey, routeLocationKey } from 'vue-router'
import Vant from 'vant'

/**
 * 页面挂载助手：全局注册 Vant（与 main.ts 一致），并提供 vue-router 的 inject 键（useRouter / useRoute）。
 * 页面里的 router.push / replace / back 都是 vi.fn()，断言跳转目标即可。
 */

export interface RouterMock {
  push: ReturnType<typeof vi.fn>
  replace: ReturnType<typeof vi.fn>
  back: ReturnType<typeof vi.fn>
  currentRoute: Record<string, unknown>
}

export function createRouterMock(
  route: { path?: string; query?: Record<string, string>; params?: Record<string, string>; fullPath?: string; name?: string } = {},
): RouterMock {
  const currentRoute = reactive({
    path: route.path ?? '/',
    query: route.query ?? {},
    params: route.params ?? {},
    fullPath: route.fullPath ?? route.path ?? '/',
    name: route.name ?? 'test',
    meta: {},
  })
  return {
    push: vi.fn(() => Promise.resolve()),
    replace: vi.fn(() => Promise.resolve()),
    back: vi.fn(() => Promise.resolve()),
    currentRoute,
  }
}

/** jsdom 缺少的浏览器 API（Vant 部分组件会用到），幂等 */
export function installDomStubs(): void {
  const g = globalThis as Record<string, unknown>
  if (typeof window.matchMedia !== 'function') {
    window.matchMedia = ((query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener() {},
      removeListener() {},
      addEventListener() {},
      removeEventListener() {},
      dispatchEvent: () => false,
    })) as typeof window.matchMedia
  }
  if (typeof g.ResizeObserver === 'undefined') {
    g.ResizeObserver = class ResizeObserverStub {
      observe() {}
      unobserve() {}
      disconnect() {}
    }
  }
  if (typeof g.IntersectionObserver === 'undefined') {
    g.IntersectionObserver = class IntersectionObserverStub {
      root = null
      rootMargin = ''
      thresholds = []
      observe() {}
      unobserve() {}
      disconnect() {}
      takeRecords() {
        return []
      }
    }
  }
  window.scrollTo = (() => {}) as typeof window.scrollTo
  if (typeof Element.prototype.scrollIntoView !== 'function') {
    Element.prototype.scrollIntoView = () => {}
  }
}

export interface MountViewOptions {
  routerMock?: RouterMock
  props?: Record<string, unknown>
  global?: Record<string, unknown>
}

/** 本文件里挂载的页面：cleanUp 时统一卸载，清掉 Vant 组件内部的定时器，避免 environment teardown 后的报错 */
const mounted: Array<{ unmount: () => void }> = []

/**
 * van-nav-bar 的最小桩：Vant 的 NavBar 在 onMounted 里会起 3 个 setTimeout（计算占位高度），
 * 用例结束后才触发会报 "window is not defined"；页头不是被测对象，直接桩掉（右侧插槽照常渲染，首页的时间在里面）。
 */
const NavBarStub = defineComponent({
  name: 'VanNavBar',
  props: { title: String, leftArrow: Boolean, rightText: String },
  emits: ['click-left', 'click-right'],
  setup(props, { emit, slots }) {
    return () =>
      h('header', { class: 'van-nav-bar page-header' }, [
        props.leftArrow ? h('a', { class: 'nav-back', onClick: () => emit('click-left') }, '‹') : null,
        h('span', { class: 'nav-title' }, props.title),
        props.rightText ? h('a', { class: 'nav-right', onClick: () => emit('click-right') }, props.rightText) : null,
        slots.right ? h('span', { class: 'nav-slot-right' }, slots.right()) : null,
      ])
  },
})

export function mountView(component: Component, options: MountViewOptions = {}) {
  installDomStubs()
  const rm = options.routerMock ?? createRouterMock()
  const wrapper = mount(component, {
    attachTo: document.body,
    props: options.props,
    global: {
      ...(options.global ?? {}),
      plugins: [Vant, ...((options.global?.plugins as Plugin[] | undefined) ?? [])],
      stubs: { VanNavBar: NavBarStub, ...((options.global?.stubs as Record<string, unknown> | undefined) ?? {}) },
      provide: {
        [routerKey as symbol]: rm,
        [routeLocationKey as symbol]: rm.currentRoute,
        ...((options.global?.provide as Record<string, unknown> | undefined) ?? {}),
      },
    },
  })
  mounted.push(wrapper)
  return wrapper
}

/** 等待异步渲染（接口 mock resolve → nextTick）；只用微任务，兼容 vi.useFakeTimers() */
export async function flush(times = 6): Promise<void> {
  for (let i = 0; i < times; i++) {
    await Promise.resolve()
    await nextTick()
    await Promise.resolve()
  }
}

/** 触发输入框的 input 事件并返回 */
export async function setInput(selector: string, value: string): Promise<void> {
  const el = document.querySelector(selector) as HTMLInputElement | null
  if (!el) throw new Error(`element not found: ${selector}`)
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
  el.dispatchEvent(new Event('change', { bubbles: true }))
  await flush()
}

/** 提交表单 */
export async function submitForm(selector: string): Promise<void> {
  const form = document.querySelector(selector) as HTMLFormElement | null
  if (!form) throw new Error(`form not found: ${selector}`)
  form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  await flush()
}

export async function click(selector: string): Promise<void> {
  const el = document.querySelector(selector) as HTMLElement | null
  if (!el) throw new Error(`element not found: ${selector}`)
  el.click()
  await flush()
}

export function text(): string {
  return document.body.textContent ?? ''
}

/** 每个用例结束后卸载挂载的页面并清空存储，避免 Vant 弹层 / 定时器互相影响 */
export function cleanUp(): void {
  for (const w of mounted.splice(0)) {
    try {
      w.unmount()
    } catch {
      /* ignore */
    }
  }
  document.body.innerHTML = ''
  localStorage.clear()
  sessionStorage.clear()
  vi.useRealTimers()
}
