import { reactive } from 'vue'
import type { VerifyCard, VerifyResultData } from '../api/verify'

/**
 * 核销流程的页面间共享状态：待确认的卡（V2 / V2a → V3）与核销结果（V3 → V4 / V4b）。
 * 内存 reactive + sessionStorage 兜底：刷新 /confirm 或 /result 时数据还在，不会白屏。
 */

export const PENDING_KEY = 'yq.verify.pending'
export const RESULT_KEY = 'yq.verify.result'

export interface PendingVerify {
  cardNo: string
  /** 扫码时有值；手输时为空 */
  dynamicCode?: string
  /** 1 扫码 ｜ 2 手输 */
  verifyType: 1 | 2
  /** POST /verify 的幂等键：同一张卡重试时复用 */
  requestId: string
  card: VerifyCard
}

export type VerifyOutcome =
  | { ok: true; data: VerifyResultData; pending: PendingVerify }
  | { ok: false; code: number; msg: string; pending?: PendingVerify | null }

interface FlowState {
  pending: PendingVerify | null
  result: VerifyOutcome | null
}

const state = reactive<FlowState>({ pending: null, result: null })

function readJson<T>(key: string): T | null {
  try {
    const raw = sessionStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : null
  } catch {
    return null
  }
}

function writeJson(key: string, value: unknown): void {
  try {
    sessionStorage.setItem(key, JSON.stringify(value))
  } catch {
    /* sessionStorage 不可用时只保留内存状态 */
  }
}

export function setPending(p: PendingVerify): void {
  state.pending = p
  writeJson(PENDING_KEY, p)
}

export function getPending(): PendingVerify | null {
  return state.pending ?? readJson<PendingVerify>(PENDING_KEY)
}

export function clearPending(): void {
  state.pending = null
  try {
    sessionStorage.removeItem(PENDING_KEY)
  } catch {
    /* ignore */
  }
}

export function setResult(r: VerifyOutcome): void {
  state.result = r
  writeJson(RESULT_KEY, r)
}

export function getResult(): VerifyOutcome | null {
  return state.result ?? readJson<VerifyOutcome>(RESULT_KEY)
}

export function clearResult(): void {
  state.result = null
  try {
    sessionStorage.removeItem(RESULT_KEY)
  } catch {
    /* ignore */
  }
}

/** 回到首页时清掉流程状态，下一次扫码从零开始 */
export function clearFlow(): void {
  clearPending()
  clearResult()
}
