import { mount, type MountingOptions } from '@vue/test-utils'
import { defineComponent, h, nextTick, reactive, type Component, type Plugin, type PropType } from 'vue'
import { routerKey, routeLocationKey } from 'vue-router'
import ElementPlus from 'element-plus'

/**
 * 测试环境 DOM 桩与页面挂载助手。
 * jsdom 没有 ResizeObserver / matchMedia，Element Plus 的 table / select / dialog / image 挂载时会用到；
 * 页面测试在 mount 之前调用 installDomStubs()（幂等，可重复调用）。
 */
export function installDomStubs(): void {
  const g = globalThis as Record<string, unknown>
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
  // jsdom 对 scrollTo / scrollIntoView 只会打印「not implemented」
  window.scrollTo = (() => {}) as typeof window.scrollTo
  if (typeof Element.prototype.scrollIntoView !== 'function') {
    Element.prototype.scrollIntoView = () => {}
  }
}

/** vue-router 的最小替身：页面里的 push / replace / back 都是 vi.fn() */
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

/**
 * el-select / el-option 的最小桩：Element Plus 的 ElSelect 在 jsdom 里会「Maximum recursive updates」，
 * 测试里换成原生 <select>（保留 v-model / change 的语义，数字型模型回传数字）。
 */
const ElSelectStub = defineComponent({
  name: 'ElSelect',
  props: {
    modelValue: { type: [String, Number, Boolean, Object, Array] as PropType<unknown>, default: '' },
    disabled: Boolean,
    placeholder: String,
    clearable: Boolean,
    filterable: Boolean,
    multiple: Boolean,
    size: String,
  },
  emits: ['update:modelValue', 'change'],
  setup(props, { emit, slots }) {
    return () =>
      h(
        'select',
        {
          class: 'el-select-stub',
          value: props.modelValue === null || props.modelValue === undefined ? '' : String(props.modelValue),
          disabled: props.disabled,
          onChange: (e: Event) => {
            const raw = (e.target as HTMLSelectElement).value
            const v = typeof props.modelValue === 'number' ? Number(raw) : raw
            emit('update:modelValue', v)
            emit('change', v)
          },
        },
        slots.default?.(),
      )
  },
})

const ElOptionStub = defineComponent({
  name: 'ElOption',
  props: { label: { type: [String, Number] as PropType<string | number>, default: '' }, value: { type: [String, Number, Boolean, Object] as PropType<unknown>, default: '' }, disabled: Boolean },
  setup(props) {
    return () => h('option', { value: props.value as string, disabled: props.disabled }, String(props.label ?? ''))
  },
})

/** el-date-picker 的最小桩：原生文本输入；range 类型用「~」分隔 */
const ElDatePickerStub = defineComponent({
  name: 'ElDatePicker',
  props: { modelValue: { type: [String, Number, Array, null] as PropType<unknown>, default: '' }, disabled: Boolean, placeholder: String, type: String },
  emits: ['update:modelValue', 'change'],
  setup(props, { emit }) {
    return () =>
      h('input', {
        class: 'el-date-stub',
        type: 'text',
        disabled: props.disabled,
        placeholder: props.placeholder,
        value: Array.isArray(props.modelValue) ? (props.modelValue as unknown[]).join(' ~ ') : String(props.modelValue ?? ''),
        onInput: (e: Event) => {
          const raw = (e.target as HTMLInputElement).value
          const v = Array.isArray(props.modelValue) || /range/i.test(props.type ?? '') ? raw.split('~').map((s) => s.trim()) : raw
          emit('update:modelValue', v)
          emit('change', v)
        },
      })
  },
})

/** el-upload 的最小桩：只渲染插槽（按钮），文件选择流程在页面方法里单测 */
const ElUploadStub = defineComponent({
  name: 'ElUpload',
  props: { disabled: Boolean },
  setup(_, { slots }) {
    return () => h('div', { class: 'el-upload-stub' }, slots.default?.())
  },
})

const DEFAULT_STUBS: Loose = {
  ElSelect: ElSelectStub,
  ElOption: ElOptionStub,
  ElDatePicker: ElDatePickerStub,
  ElUpload: ElUploadStub,
}

export interface MountPageOptions extends Omit<MountingOptions<unknown>, 'global'> {
  global?: MountingOptions<unknown>['global']
  routerMock?: RouterMock
}

const mounted: Array<{ unmount: () => void }> = []

/**
 * 以全局注册 Element Plus 的方式挂载页面（与 main.ts 一致）。
 * teleport 默认替换成就地渲染的桩，对话框 / 抽屉 / 下拉内容都能在 wrapper 里找到；
 * el-select / el-date-picker / el-upload 换成最小桩（见 DEFAULT_STUBS）；
 * 传入 routerMock 时提供 useRouter / useRoute（否则页面里的路由跳转是 undefined）。
 */
export function mountPage(component: Component, options: MountPageOptions = {}) {
  installDomStubs()
  const rm = options.routerMock ?? createRouterMock()
  const { routerMock: _ignored, ...rest } = options
  const wrapper = mount(component, {
    ...rest,
    global: {
      ...rest.global,
      plugins: [ElementPlus, ...((rest.global?.plugins as Plugin[] | undefined) ?? [])],
      stubs: { teleport: true, ...DEFAULT_STUBS, ...(rest.global?.stubs ?? {}) },
      provide: {
        [routerKey as symbol]: rm,
        [routeLocationKey as symbol]: rm.currentRoute,
        ...(rest.global?.provide as Record<string, unknown> | undefined),
      },
    },
  })
  mounted.push(wrapper)
  return wrapper
}

/** 每个用例结束后卸载页面并清空存储 */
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

/** 等待异步渲染：接口 mock resolve → nextTick → 让出一轮宏任务（FileReader / Transition 等） */
export async function flush(times = 3): Promise<void> {
  for (let i = 0; i < times; i++) {
    await Promise.resolve()
    await Promise.resolve()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

/** el-form-item 的错误文案是 refDebounced(100ms) 后才渲染：需要断言表单错误文案时用这个 */
export async function flushDebounced(): Promise<void> {
  await flush()
  await new Promise((r) => setTimeout(r, 130))
  await flush()
}
