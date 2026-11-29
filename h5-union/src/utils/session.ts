import { TOKEN_KEY } from '../api/http'

/** token 的 localStorage key（与 http.ts / router 的 TOKEN_KEY 同名） */
export { TOKEN_KEY }

/**
 * 工会端登录态（localStorage）：
 * - yq.channel.token          token
 * - yq.channel.inviteCode     入口链接里的邀请码
 * - yq.channel.info           JSON { channelName, contactName, contactMobileMask }
 */
export const INVITE_KEY = 'yq.channel.inviteCode'
export const INFO_KEY = 'yq.channel.info'

export interface ChannelInfo {
  channelName?: string
  contactName?: string
  contactMobileMask?: string
  channelId?: number
}

export function saveInviteCode(code: string): void {
  localStorage.setItem(INVITE_KEY, code.trim())
}

/** 当前邀请码：优先 localStorage */
export function inviteCode(): string {
  return localStorage.getItem(INVITE_KEY) ?? ''
}

export function saveChannelInfo(info: ChannelInfo): void {
  localStorage.setItem(INFO_KEY, JSON.stringify(info))
}

/** 登录信息；缺失返回空对象 */
export function channelInfo(): ChannelInfo {
  try {
    const raw = localStorage.getItem(INFO_KEY)
    return raw ? (JSON.parse(raw) as ChannelInfo) : {}
  } catch {
    return {}
  }
}

/** 单位名称：优先 channelName，缺失再用 unitName */
export function unitNameOf(info: { channelName?: string; unitName?: string } | null | undefined): string {
  return info?.channelName || info?.unitName || ''
}

export function hasToken(): boolean {
  return !!localStorage.getItem(TOKEN_KEY)
}

/** 退出 / 2001：清 token 与登录信息，保留邀请码（下次仍走同一入口） */
export function clearChannelSession(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(INFO_KEY)
}
