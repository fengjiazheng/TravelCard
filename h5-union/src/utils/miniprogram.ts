/**
 * 微信小程序 web-view 环境（第五轮差距 #5）：登录页在 web-view 里打开时，底部显示「个人购卡请返回小程序首页」。
 *
 * - 页面里不预先放微信 JS-SDK 的 <script>：只有用户点了「返回小程序」才动态注入 jweixin，
 *   普通浏览器、微信内置浏览器里不显示那一行，也不加载任何外部脚本。
 * - `window.__wxjs_environment` 是微信注入的，在小程序 web-view 里为 'miniprogram'，但要等 WeixinJSBridgeReady
 *   之后才有值；所以先看它，没有就监听一次 WeixinJSBridgeReady 再判断，不在微信里 300ms 后按「不在小程序」处理。
 */

/** 微信 JS-SDK（web-view 里用 wx.miniProgram.navigateBack 跳回小程序） */
const JWEIXIN_SRC = 'https://res.wx.qq.com/open/js/jweixin-1.6.0.js'
/** 不在微信里时等 WeixinJSBridgeReady 的上限 */
const ENV_WAIT_MS = 300
/** 弱网下脚本一直不 onload / onerror 时的上限 */
const SCRIPT_WAIT_MS = 5000
const BRIDGE_READY_EVENT = 'WeixinJSBridgeReady'
const ENV_MINIPROGRAM = 'miniprogram'

/** 只声明用到的部分 */
interface WxMiniProgram {
  navigateBack: (options?: { delta?: number }) => void
}

interface WxSdk {
  miniProgram?: WxMiniProgram
}

declare global {
  interface Window {
    /** 微信注入：小程序 web-view 里为 'miniprogram'（WeixinJSBridgeReady 之后才有值） */
    __wxjs_environment?: string
    /** 微信 JS-SDK（jweixin 加载后才有） */
    wx?: WxSdk
  }
}

function currentWx(): WxSdk | null {
  return typeof window !== 'undefined' && window.wx ? window.wx : null
}

/** 是否已在小程序 web-view 里（同步判断；页面加载早期可能还没注入，见 whenMiniprogramEnv） */
export function isInMiniprogram(): boolean {
  return typeof window !== 'undefined' && window.__wxjs_environment === ENV_MINIPROGRAM
}

/**
 * 等环境确定：已在小程序里立刻 resolve true；否则监听一次 WeixinJSBridgeReady，触发后再判断；
 * 不在微信里（或不是小程序）ENV_WAIT_MS 后 resolve false。
 */
export function whenMiniprogramEnv(): Promise<boolean> {
  if (isInMiniprogram()) return Promise.resolve(true)
  if (typeof document === 'undefined' || typeof document.addEventListener !== 'function') return Promise.resolve(false)
  return new Promise((resolve) => {
    let settled = false
    let timer: ReturnType<typeof setTimeout> | null = null
    const finish = (value: boolean): void => {
      if (settled) return
      settled = true
      if (timer) clearTimeout(timer)
      document.removeEventListener(BRIDGE_READY_EVENT, onBridgeReady)
      resolve(value)
    }
    const onBridgeReady = (): void => finish(isInMiniprogram())
    timer = setTimeout(() => finish(false), ENV_WAIT_MS)
    document.addEventListener(BRIDGE_READY_EVENT, onBridgeReady, false)
  })
}

let loading: Promise<WxSdk | null> | null = null

/** 动态注入 jweixin 并等待加载；同一次加载只注入一个 script。加载失败、超时或没有 wx 时 resolve null。 */
function loadJweixin(): Promise<WxSdk | null> {
  const ready = currentWx()
  if (ready?.miniProgram) return Promise.resolve(ready)
  if (loading) return loading
  loading = new Promise<WxSdk | null>((resolve) => {
    if (typeof document === 'undefined' || !document.head) {
      resolve(null)
      return
    }
    const script = document.createElement('script')
    let settled = false
    let timer: ReturnType<typeof setTimeout> | null = null
    // onload 后 window.wx 不存在（被拦截、内容不对）也按失败处理
    const settle = (wx: WxSdk | null): void => {
      if (settled) return
      settled = true
      if (timer) clearTimeout(timer)
      script.onload = null
      script.onerror = null
      resolve(wx)
    }
    script.src = JWEIXIN_SRC
    script.async = true
    script.onload = () => settle(currentWx())
    script.onerror = () => settle(null)
    timer = setTimeout(() => settle(currentWx()), SCRIPT_WAIT_MS)
    document.head.appendChild(script)
  })
  // 结束后清掉缓存：失败（含超时）后下次点击会重试，成功后走上面的 currentWx() 分支
  loading.then(
    () => {
      loading = null
    },
    () => {
      loading = null
    },
  )
  return loading
}

/** 回到小程序（wx.miniProgram.navigateBack）；加载失败或 wx 不存在时 resolve false，不抛错。 */
export async function backToMiniprogram(): Promise<boolean> {
  const wx = await loadJweixin()
  const miniProgram = wx?.miniProgram
  if (!miniProgram || typeof miniProgram.navigateBack !== 'function') return false
  try {
    miniProgram.navigateBack()
    return true
  } catch {
    return false
  }
}
