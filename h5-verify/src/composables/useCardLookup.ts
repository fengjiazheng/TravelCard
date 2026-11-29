import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { fetchCardByCode, fetchCardByNo } from '../api/verify'
import { clearPending, setPending, setResult } from '../store/verify-flow'
import { markMustChangePwd } from '../utils/session'
import { classifyApiError } from '../utils/verify-status'
import { uuid } from '../utils/uuid'
import { busyToast, networkDialog } from '../utils/feedback'

export type LookupResult = { ok: true } | { ok: false; reason: 'busy' | 'stay' | 'cancelled'; msg: string }

/**
 * 查卡（扫码 GET /verify/card、手输 GET /verify/card/by-no）的统一处理：
 * 成功 → 存待确认的卡 → /confirm；失败按 classifyApiError 分流（网络异常弹窗 / 改密 / 失败页 / 本页提示）。
 */
export function useCardLookup() {
  const router = useRouter()
  const busy = ref(false)

  async function lookup(kind: 'scan' | 'manual', cardNo: string, dynamicCode?: string): Promise<LookupResult> {
    if (busy.value) return { ok: false, reason: 'cancelled', msg: '' }
    busy.value = true
    try {
      const card = kind === 'scan' ? await fetchCardByCode(cardNo, dynamicCode ?? '') : await fetchCardByNo(cardNo)
      setPending({
        cardNo,
        dynamicCode: kind === 'scan' ? dynamicCode : undefined,
        verifyType: kind === 'scan' ? 1 : 2,
        requestId: uuid(),
        card,
      })
      await router.push('/confirm')
      return { ok: true }
    } catch (e) {
      return handleLookupError(e, kind)
    } finally {
      busy.value = false
    }
  }

  function handleLookupError(e: unknown, kind: 'scan' | 'manual'): LookupResult {
    const out = classifyApiError(e, { cardNotFoundStays: kind === 'manual' })
    switch (out.kind) {
      case 'network':
        clearPending()
        networkDialog()
        return { ok: false, reason: 'cancelled', msg: '' }
      case 'mustChangePwd':
        markMustChangePwd()
        router.push('/change-password')
        return { ok: false, reason: 'cancelled', msg: '' }
      case 'unauthorized':
        router.push('/login')
        return { ok: false, reason: 'cancelled', msg: '' }
      case 'busy':
        busyToast()
        return { ok: false, reason: 'busy', msg: out.msg }
      case 'stay':
        return { ok: false, reason: 'stay', msg: out.msg }
      case 'forbidden':
      case 'fail':
        setResult({ ok: false, code: out.kind === 'forbidden' ? 2002 : out.code, msg: out.msg, pending: null })
        clearPending()
        router.push('/result')
        return { ok: false, reason: 'cancelled', msg: '' }
      default:
        return { ok: false, reason: 'cancelled', msg: '' }
    }
  }

  return { busy, lookup }
}
