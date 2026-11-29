import { post } from './http'

/** 工会端登录（文档 7.2.3 #37 / #38） */

export interface SmsResult {
  ok?: boolean
  /** 可再次发送的秒数 */
  resendAfter?: number
}

export interface ChannelLoginResult {
  token: string
  expiresIn?: number
  channelName?: string
  contactName?: string
  channelId?: number
}

/** #37 POST /channel/sms；1001（手机号未建档 / 邀请码无效 / 发送过于频繁） */
export function sendSms(mobile: string, inviteCode: string): Promise<SmsResult> {
  return post<SmsResult>('/channel/sms', { mobile, inviteCode })
}

/** #38 POST /channel/login；2003（验证码错误或过期）、1001（未建档） */
export function login(mobile: string, smsCode: string, inviteCode: string): Promise<ChannelLoginResult> {
  return post<ChannelLoginResult>('/channel/login', { mobile, smsCode, inviteCode })
}
