import { describe, expect, it } from 'vitest'
import { AdminRole } from '../roles'
import {
  SETTLE_ACTION_LABELS,
  benefitTypeText,
  centsToAmount,
  channelOrderStatusText,
  defaultRecordRange,
  deliverModeText,
  isSupplementTimeValid,
  itemTypeText,
  onOffText,
  parseExcludeDates,
  payStatusText,
  recordStatusText,
  redeemStatusText,
  settleActions,
  settleExcludeText,
  settleTotals,
  sourceText,
  statementIdOf,
  statementStatusText,
  supplementTimeRange,
  toCents,
  unitTypeText,
  verifyRoleText,
  verifyTypeText,
} from '../ops'

describe('ops 状态文案', () => {
  it('核销方式 / 记录状态 / 计费 / 结算单 / 明细类型 / 角色 / 商户 / 权益 / 兑换码 / 团购单 / 付款 / 发放 / 来源 / 单位 / 启停', () => {
    expect(verifyTypeText(1)).toBe('扫码')
    expect(verifyTypeText(2)).toBe('手输卡号')
    expect(verifyTypeText(3)).toBe('后台补录')
    expect(recordStatusText(1)).toBe('有效')
    expect(recordStatusText(2)).toBe('已撤销')
    expect(settleExcludeText(0)).toBe('计费')
    expect(settleExcludeText(1)).toBe('不计费')
    expect(statementStatusText(0)).toBe('草稿')
    expect(statementStatusText(1)).toBe('待确认')
    expect(statementStatusText(2)).toBe('已确认')
    expect(statementStatusText(3)).toBe('已付款')
    expect(statementStatusText(4, '自定义')).toBe('自定义')
    expect(itemTypeText(1)).toBe('核销明细')
    expect(itemTypeText(2)).toBe('红字冲减')
    expect(itemTypeText(3)).toBe('封顶核减')
    expect(verifyRoleText(1)).toBe('检票员')
    expect(verifyRoleText(2)).toBe('景区管理员')
    expect(benefitTypeText(1)).toBe('免首道门票')
    expect(benefitTypeText(2)).toBe('折扣')
    expect(benefitTypeText(3)).toBe('免费体验')
    expect(redeemStatusText(0)).toBe('未使用')
    expect(redeemStatusText(1)).toBe('已使用')
    expect(redeemStatusText(2)).toBe('已作废')
    expect(channelOrderStatusText(0)).toBe('待提交')
    expect(channelOrderStatusText(1)).toBe('待付款')
    expect(channelOrderStatusText(2)).toBe('执行中')
    expect(channelOrderStatusText(3)).toBe('已完成')
    expect(channelOrderStatusText(4)).toBe('已取消')
    expect(payStatusText(0)).toBe('待付款')
    expect(payStatusText(1)).toBe('已确认')
    expect(deliverModeText(1)).toBe('兑换码')
    expect(deliverModeText(2)).toBe('名单开卡')
    expect(sourceText(1)).toBe('工会 H5 自助下单')
    expect(sourceText(2)).toBe('运营后台代下单')
    expect(unitTypeText(1)).toBe('工会')
    expect(unitTypeText(4)).toBe('社区')
    expect(onOffText(1)).toBe('启用')
    expect(onOffText(0)).toBe('停用')
    expect(onOffText(null)).toBe('—')
    expect(verifyTypeText(null)).toBe('—')
    expect(verifyTypeText(9)).toBe('9')
  })
})

describe('settleActions：5 种状态 × 3 种角色', () => {
  const roles: AdminRole[] = ['OPERATOR', 'FINANCE', 'SUPER_ADMIN']
  it('所有角色都能查看明细 / 导出', () => {
    for (const s of [0, 1, 2, 3, 4]) for (const r of roles) expect(settleActions(s, r)).toEqual(expect.arrayContaining(['detail', 'export']))
  })
  it('草稿(0)：财务 / 超管可「确认封顶核减并发出」，运营不可以', () => {
    expect(settleActions(0, 'FINANCE')).toContain('cap')
    expect(settleActions(0, 'SUPER_ADMIN')).toContain('cap')
    expect(settleActions(0, 'OPERATOR')).not.toContain('cap')
  })
  it('待确认(1)：只读', () => {
    for (const r of roles) expect(settleActions(1, r)).toEqual(['detail', 'export'])
  })
  it('已确认(2)：财务 / 超管可「登记付款」', () => {
    expect(settleActions(2, 'FINANCE')).toContain('pay')
    expect(settleActions(2, 'SUPER_ADMIN')).toContain('pay')
    expect(settleActions(2, 'OPERATOR')).not.toContain('pay')
  })
  it('有异议(4)：可查看异议 / 去复核；运营 / 超管可「红字冲减重出单」', () => {
    expect(settleActions(4, 'FINANCE')).toEqual(expect.arrayContaining(['objections', 'review']))
    expect(settleActions(4, 'FINANCE')).not.toContain('regenerate')
    expect(settleActions(4, 'OPERATOR')).toContain('regenerate')
    expect(settleActions(4, 'SUPER_ADMIN')).toContain('regenerate')
    expect(SETTLE_ACTION_LABELS.regenerate).toBe('红字冲减重出单')
  })
  it('已付款(3)：只读', () => {
    expect(settleActions(3, 'SUPER_ADMIN')).toEqual(['detail', 'export'])
  })
})

describe('金额：字符串精确运算', () => {
  it('toCents / centsToAmount 支持负数、千分位、全角负号', () => {
    expect(toCents('20300.00')).toBe(2030000)
    expect(toCents('-3860.00')).toBe(-386000)
    expect(toCents('−¥3,860.00')).toBe(-386000)
    expect(toCents(25)).toBe(2500)
    expect(toCents('')).toBe(0)
    expect(toCents(null)).toBe(0)
    expect(toCents('abc')).toBe(0)
    expect(centsToAmount(2030000)).toBe('20300.00')
    expect(centsToAmount(-386000)).toBe('-3860.00')
    expect(centsToAmount(5)).toBe('0.05')
  })
  it('settleTotals：按次合计 − 红字 − 封顶 = 应结合计', () => {
    const t = settleTotals([
      { verifyCount: 812, unitPrice: '25.00', countAmount: '20300.00', adjustAmount: '0.00', capDeduction: '-3860.00', payableAmount: '16440.00' },
      { verifyCount: 361, unitPrice: '18.00', countAmount: '6498.00', adjustAmount: '-180.00', capDeduction: '0.00', payableAmount: '6318.00' },
    ])
    expect(t.verifyCount).toBe(1173)
    expect(t.countAmount).toBe('26798.00')
    expect(t.adjustAmount).toBe('-180.00')
    expect(t.capDeduction).toBe('-3860.00')
    expect(t.payableAmount).toBe('22758.00')
    expect(t.unitPrices).toEqual(['25.00', '18.00'])
    // 按次 − 红字 − 封顶 = 应结（这里红字冲减本身是负数，所以是加回来）
    expect(toCents(t.countAmount) + toCents(t.adjustAmount) + toCents(t.capDeduction)).toBe(toCents(t.payableAmount))
  })
  it('settleTotals 空值不崩', () => {
    const t = settleTotals([])
    expect(t.payableAmount).toBe('0.00')
    expect(settleTotals(null).verifyCount).toBe(0)
  })
})

describe('后台补录时间窗口：[今天 − 30 天, 昨天]', () => {
  const today = new Date('2026-11-27T10:00:00')
  it('supplementTimeRange', () => {
    expect(supplementTimeRange(today)).toEqual({ start: '2026-10-28 00:00:00', end: '2026-11-26 23:59:59' })
  })
  it('isSupplementTimeValid：昨天 / 30 天前 有效；今天 / 31 天前 无效', () => {
    expect(isSupplementTimeValid('2026-11-26 16:20:00', today)).toBe(true)
    expect(isSupplementTimeValid('2026-10-28 00:00:00', today)).toBe(true)
    expect(isSupplementTimeValid('2026-11-27 00:00:00', today)).toBe(false)
    expect(isSupplementTimeValid('2026-10-27 23:59:59', today)).toBe(false)
    expect(isSupplementTimeValid('', today)).toBe(false)
    expect(isSupplementTimeValid('not a date', today)).toBe(false)
  })
  it('defaultRecordRange：昨天至今天', () => {
    expect(defaultRecordRange(today)).toEqual({ start: '2026-11-26 00:00:00', end: '2026-11-27 23:59:59' })
  })
})

describe('statementIdOf / parseExcludeDates', () => {
  it('statementIdOf：id / statementId / 缺失', () => {
    expect(statementIdOf({ id: 7 })).toBe(7)
    expect(statementIdOf({ statementId: 8 })).toBe(8)
    expect(statementIdOf({ id: null, statementId: null })).toBeNull()
    expect(statementIdOf({ id: '', statementId: 'abc' })).toBeNull()
    expect(statementIdOf(null)).toBeNull()
  })
  it('parseExcludeDates：数组 / JSON 字符串 / 逗号分隔 / 空', () => {
    expect(parseExcludeDates(['2026-10-01~2026-10-07'])).toEqual(['2026-10-01~2026-10-07'])
    expect(parseExcludeDates('["2026-10-01~2026-10-07","2026-01-01"]')).toEqual(['2026-10-01~2026-10-07', '2026-01-01'])
    expect(parseExcludeDates('2026-10-01~2026-10-07,2026-01-01')).toEqual(['2026-10-01~2026-10-07', '2026-01-01'])
    expect(parseExcludeDates(null)).toEqual([])
    expect(parseExcludeDates('')).toEqual([])
  })
})
