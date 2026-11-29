import { describe, expect, it } from 'vitest'
import {
  ADMIN_ROLE_OPTIONS,
  REFUND_ACTION_LABELS,
  ROLE_MATRIX,
  bizTypeText,
  cardStatusTagType,
  cardStatusText,
  channelTypeText,
  formatRate,
  isValidIdCard,
  isValidMobile,
  isValidPersonName,
  payTypeText,
  refundActions,
  refundStatusText,
  refundTypeText,
  roleText,
  sourceTypeText,
  todoLinkOf,
  verifyStatusText,
} from '../trade'

describe('trade 状态文案', () => {
  it('卡状态：5 + verifyStatus=2 → 审核不通过', () => {
    expect(cardStatusText(0)).toBe('待实名')
    expect(cardStatusText(1)).toBe('有效')
    expect(cardStatusText(2)).toBe('已过期')
    expect(cardStatusText(3)).toBe('已冻结')
    expect(cardStatusText(4)).toBe('已退款')
    expect(cardStatusText(5)).toBe('审核中')
    expect(cardStatusText(5, 2)).toBe('审核不通过')
    expect(cardStatusText(6)).toBe('已作废')
    expect(cardStatusText(1, undefined, '后端文案')).toBe('后端文案')
    expect(cardStatusText(null)).toBe('—')
  })
  it('卡状态标签颜色', () => {
    expect(cardStatusTagType(1)).toBe('success')
    expect(cardStatusTagType(3)).toBe('danger')
    expect(cardStatusTagType(5, 2)).toBe('danger')
    expect(cardStatusTagType(0)).toBe('warning')
  })
  it('来源 / 业务类型 / 退款类型 / 退款状态 / 学生证核验 / 渠道 / 支付方式 / 角色', () => {
    expect(sourceTypeText(1)).toBe('个人自购')
    expect(sourceTypeText(2)).toBe('兑换码')
    expect(sourceTypeText(3)).toBe('批量开卡')
    expect(bizTypeText(1)).toBe('购卡')
    expect(bizTypeText(2)).toBe('续费')
    expect(bizTypeText(3)).toBe('补差价')
    expect(refundTypeText(1)).toBe('系统自动·未实名超期')
    expect(refundTypeText(4)).toBe('客服受理的例外')
    expect(refundStatusText(1)).toBe('客服受理中')
    expect(refundStatusText(2)).toBe('待财务审核')
    expect(refundStatusText(3)).toBe('待打款')
    expect(refundStatusText(4)).toBe('已退款')
    expect(refundStatusText(5)).toBe('已驳回')
    expect(verifyStatusText(0)).toBe('待审')
    expect(verifyStatusText(1)).toBe('通过')
    expect(verifyStatusText(2)).toBe('驳回')
    expect(channelTypeText(1)).toBe('工会')
    expect(channelTypeText(2)).toBe('市民')
    expect(channelTypeText(3)).toBe('学生')
    expect(channelTypeText(3, '自定义')).toBe('自定义')
    expect(payTypeText('wechat')).toBe('微信支付')
    expect(payTypeText('offline')).toBe('对公转账')
    expect(payTypeText('x', '后端文案')).toBe('后端文案')
    expect(payTypeText(null)).toBe('—')
    expect(roleText('SUPER_ADMIN')).toBe('超级管理员')
    expect(roleText('OPERATOR')).toBe('运营专员')
    expect(roleText('FINANCE')).toBe('财务')
    expect(ADMIN_ROLE_OPTIONS).toHaveLength(3)
  })
})

describe('formatRate：小数或百分数都显示成「60.2%」', () => {
  it('小数', () => {
    expect(formatRate(0.602)).toBe('60.2%')
    expect(formatRate(1)).toBe('100.0%')
    expect(formatRate(0)).toBe('0.0%')
    expect(formatRate('0.5')).toBe('50.0%')
  })
  it('百分数', () => {
    expect(formatRate(60.2)).toBe('60.2%')
    expect(formatRate('43')).toBe('43.0%')
    expect(formatRate(100)).toBe('100.0%')
  })
  it('空值 / 非数字', () => {
    expect(formatRate(null)).toBe('—')
    expect(formatRate('')).toBe('—')
    expect(formatRate('abc')).toBe('—')
  })
})

describe('refundActions：按状态与角色', () => {
  it('客服受理中(1)：运营 / 超管可受理通过；所有后台角色可驳回', () => {
    expect(refundActions(1, 'OPERATOR')).toEqual(['accept', 'reject'])
    expect(refundActions(1, 'SUPER_ADMIN')).toEqual(['accept', 'reject'])
    expect(refundActions(1, 'FINANCE')).toEqual(['reject'])
    expect(refundActions(1, null)).toEqual(['reject'])
  })
  it('待财务审核(2)：财务 / 超管可审核并发起退款；运营只能驳回', () => {
    expect(refundActions(2, 'FINANCE')).toEqual(['approve', 'reject'])
    expect(refundActions(2, 'SUPER_ADMIN')).toEqual(['approve', 'reject'])
    expect(refundActions(2, 'OPERATOR')).toEqual(['reject'])
  })
  it('其它状态无操作', () => {
    expect(refundActions(0, 'SUPER_ADMIN')).toEqual([])
    expect(refundActions(3, 'FINANCE')).toEqual([])
    expect(refundActions(4, 'FINANCE')).toEqual([])
    expect(refundActions(5, 'OPERATOR')).toEqual([])
    expect(REFUND_ACTION_LABELS.approve).toBe('审核并发起退款')
  })
})

describe('ROLE_MATRIX（3.7）', () => {
  it('修改全局参数 / 后台账号仅超管；结算出单运营与财务都可以；封顶核减确认仅财务', () => {
    const find = (p: string) => ROLE_MATRIX.find((r) => r.point === p)!
    expect(find('修改全局参数')).toMatchObject({ operator: false, finance: false, super: true })
    expect(find('结算出单')).toMatchObject({ operator: true, finance: true, super: true })
    expect(find('封顶核减确认')).toMatchObject({ operator: false, finance: true, super: true })
    expect(find('逐笔复核 / 红字冲减重出单')).toMatchObject({ operator: true, finance: false, super: true })
    expect(ROLE_MATRIX.length).toBeGreaterThanOrEqual(17)
  })
})

describe('todoLinkOf：工作台待办的跳转契约', () => {
  it('待审学生证 → /holders/verify?verifyStatus=0；已支付未开卡 → /orders?tab=paidUnopened', () => {
    expect(todoLinkOf('studentVerify', '2026-11')).toEqual({ path: '/holders/verify', query: { verifyStatus: '0' } })
    expect(todoLinkOf('abnormalHolder', '2026-11')).toEqual({ path: '/holders/verify', query: { tab: 'abnormal' } })
    expect(todoLinkOf('paidUnopened', '2026-11')).toEqual({ path: '/orders', query: { tab: 'paidUnopened' } })
  })
  it('结算单类待办带月份', () => {
    expect(todoLinkOf('statementCap', '2026-11')).toEqual({ path: '/settle', query: { status: '0', month: '2026-11' } })
    expect(todoLinkOf('statementObjection', '2026-11')).toEqual({ path: '/settle', query: { status: '4', month: '2026-11' } })
  })
  it('未知 key → null', () => {
    expect(todoLinkOf('unknown', '2026-11')).toBeNull()
    expect(todoLinkOf(undefined, '2026-11')).toBeNull()
  })
})

describe('换绑格式校验', () => {
  it('身份证校验位', () => {
    expect(isValidIdCard('11010519491231002X')).toBe(true)
    expect(isValidIdCard('110105194912310021')).toBe(false)
    expect(isValidIdCard('1234')).toBe(false)
    expect(isValidIdCard('11010519491231002x')).toBe(true)
  })
  it('手机号 / 姓名', () => {
    expect(isValidMobile('13800005678')).toBe(true)
    expect(isValidMobile('23800005678')).toBe(false)
    expect(isValidMobile('1380000567')).toBe(false)
    expect(isValidPersonName('张三')).toBe(true)
    expect(isValidPersonName('欧阳·娜娜')).toBe(true)
    expect(isValidPersonName('张')).toBe(false)
    expect(isValidPersonName('张三123')).toBe(false)
  })
})
