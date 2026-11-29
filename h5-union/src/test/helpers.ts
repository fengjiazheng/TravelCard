import { mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, reactive } from 'vue'
import { routerKey, routeLocationKey } from 'vue-router'
import Vant from 'vant'

/**
 * 页面挂载助手：全局注册 Vant（与 main.ts 一致），并提供 vue-router 的 inject 键（useRouter / useRoute）。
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

type Loose = Record<string, unknown>

/** jsdom 缺少的浏览器 API（幂等） */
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

/** van-nav-bar / van-steps / van-progress 的最小桩（Vant 部分组件在 jsdom 里有定时器问题，且不是被测对象） */
const NavBarStub = defineComponent({
  name: 'VanNavBar',
  props: { title: String, leftArrow: Boolean, rightText: String },
  emits: ['click-left', 'click-right'],
  setup(props, { emit }) {
    return () =>
      h('header', { class: 'page-header' }, [
        props.leftArrow ? h('a', { class: 'nav-back', onClick: () => emit('click-left') }, '‹') : null,
        h('span', { class: 'nav-title' }, props.title),
        props.rightText ? h('a', { class: 'nav-right', onClick: () => emit('click-right') }, props.rightText) : null,
      ])
  },
})

const StepsStub = defineComponent({
  name: 'VanSteps',
  props: { active: { type: Number, default: 0 } },
  setup(props, { slots }) {
    return () => h('div', { class: 'van-steps-stub' }, slots.default?.())
  },
})

const StepStub = defineComponent({
  name: 'VanStep',
  setup(_, { slots }) {
    return () => h('div', { class: 'van-step-stub' }, slots.default?.())
  },
})

const ProgressStub = defineComponent({
  name: 'VanProgress',
  props: { percentage: { type: Number, default: 0 } },
  setup(props) {
    return () => h('div', { class: 'van-progress-stub', 'data-pct': String(props.percentage) })
  },
})

const ListStub = defineComponent({
  name: 'VanList',
  props: { loading: Boolean, finished: Boolean },
  emits: ['update:loading'],
  setup(props, { slots }) {
    return () => h('div', { class: 'van-list-stub' }, slots.default?.())
  },
})

const TabsStub = defineComponent({
  name: 'VanTabs',
  props: { active: { type: [String, Number], default: 0 } },
  emits: ['update:active', 'change'],
  setup(_, { slots }) {
    return () => h('div', { class: 'van-tabs-stub' }, slots.default?.())
  },
})

const TabStub = defineComponent({
  name: 'VanTab',
  props: { title: String, name: [String, Number] },
  setup(props) {
    return () => h('div', { class: 'van-tab-stub' }, String(props.title ?? props.name ?? ''))
  },
})

const DEFAULT_STUBS: Loose = {
  VanNavBar: NavBarStub,
  VanSteps: StepsStub,
  VanStep: StepStub,
  VanProgress: ProgressStub,
  VanList: ListStub,
  VanTabs: TabsStub,
  VanTab: TabStub,
}

export interface MountViewOptions {
  routerMock?: RouterMock
  props?: Record<string, unknown>
}

const mounted: Array<{ unmount: () => void }> = []

export function mountView(component: Parameters<typeof mount>[0], options: MountViewOptions = {}) {
  installDomStubs()
  const rm = options.routerMock ?? createRouterMock()
  const wrapper = mount(component, {
    attachTo: document.body,
    props: options.props,
    global: {
      plugins: [Vant],
      stubs: DEFAULT_STUBS as never,
      provide: {
        [routerKey as symbol]: rm,
        [routeLocationKey as symbol]: rm.currentRoute,
      },
    },
  })
  mounted.push(wrapper)
  return wrapper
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

/** 等待异步渲染（只用微任务，兼容 vi.useFakeTimers()） */
export async function flush(times = 6): Promise<void> {
  for (let i = 0; i < times; i++) {
    await Promise.resolve()
    await nextTick()
    await Promise.resolve()
  }
}

/** jsdom 的 Blob 没有 .text() / stream：用 FileReader 读内容 */
export async function blobText(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result ?? ''))
    reader.onerror = () => reject(reader.error ?? new Error('read blob failed'))
    reader.readAsText(blob)
  })
}
