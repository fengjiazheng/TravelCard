import { describe, expect, it } from 'vitest'
import { deliverModeText, formatRate, orderActions, orderStatusText, payStatusText, ratePercent, redeemStatusText, sourceText, unitTypeText } from '../status'

const base = { id: 5, orderNo: 'GH001' }

describe('status 文案', () => {
  it('团购单 / 付款 / 发放模式 / 来源 / 兑换码 / 单位类型', () => {
    expect(orderStatusText(0)).toBe('待提交')
    expect(orderStatusText(1)).toBe('待付款')
    expect(orderStatusText(2)).toBe('执行中')
    expect(orderStatusText(3)).toBe('已完成')
    expect(orderStatusText(4)).toBe('已取消')
    expect(orderStatusText(2, '自定义')).toBe('自定义')
    expect(payStatusText(0)).toBe('待付款')
    expect(payStatusText(1)).toBe('已确认')
    expect(deliverModeText(1)).toBe('兑换码')
    expect(deliverModeText(2)).toBe('名单开卡')
    expect(sourceText(1)).toBe('工会 H5 自助下单')
    expect(sourceText(2)).toBe('运营后台代下单')
    expect(redeemStatusText(0)).toBe('未使用')
    expect(redeemStatusText(1)).toBe('已使用')
    expect(redeemStatusText(2)).toBe('已作废')
    expect(unitTypeText(1)).toBe('工会')
    expect(unitTypeText(4)).toBe('社区')
    expect(orderStatusText(null)).toBe('—')
  })
})

describe('orderActions：按状态返回操作列表（4.3 G0a 的表）', () => {
  it('待提交(0)：继续填写 → contract', () => {
    expect(orderActions({ ...base, status: 0 })).toEqual([{ key: 'continue', label: '继续填写', to: '/orders/5/contract', primary: true }])
  })
  it('待付款(1)：查看收款信息、上传 / 替换合同 → contract', () => {
    expect(orderActions({ ...base, status: 1 })).toEqual([
      { key: 'pay-info', label: '查看收款信息', to: '/orders/5/contract', primary: true },
      { key: 'contract', label: '上传 / 替换合同', to: '/orders/5/contract', primary: false },
    ])
  })
  it('执行中(2)：名单导入 / 兑换码 / 进度与对账，按 deliverMode 高亮', () => {
    const codes = orderActions({ ...base, status: 2, deliverMode: 1 })
    expect(codes.map((a) => a.to)).toEqual(['/orders/5/import', '/orders/5/codes', '/orders/5/progress'])
    expect(codes.find((a) => a.key === 'codes')?.primary).toBe(true)
    expect(codes.find((a) => a.key === 'import')?.primary).toBe(false)
    const roster = orderActions({ ...base, status: 2, deliverMode: 2 })
    expect(roster.find((a) => a.key === 'import')?.primary).toBe(true)
    expect(roster.find((a) => a.key === 'codes')?.primary).toBe(false)
  })
  it('已完成(3)：下载对账单（无跳转，由页面处理）', () => {
    expect(orderActions({ ...base, status: 3 })).toEqual([{ key: 'statement', label: '下载对账单', to: undefined, primary: false }])
  })
  it('已取消(4)：只读（空列表）', () => {
    expect(orderActions({ ...base, status: 4 })).toEqual([])
  })
  it('后端 actions[] 若带 {key,label} 则用它的 label', () => {
    expect(orderActions({ ...base, status: 0, actions: [{ key: 'continue', label: '去填写' }] })[0].label).toBe('去填写')
    expect(orderActions({ ...base, status: 2, deliverMode: 1, actions: ['codes'] }).find((a) => a.key === 'codes')?.label).toBe('codes')
  })
})

describe('formatRate / ratePercent', () => {
  it('小数 ≤1 按小数处理；>1 按百分数处理', () => {
    expect(formatRate(0.643)).toBe('64.3%')
    expect(formatRate(64.3)).toBe('64.3%')
    expect(formatRate(1)).toBe('100.0%')
    expect(formatRate('0.5')).toBe('50.0%')
    expect(formatRate(null)).toBe('—')
    expect(formatRate('abc')).toBe('—')
  })
  it('ratePercent 夹在 0~100', () => {
    expect(ratePercent(0.643)).toBe(64.3)
    expect(ratePercent(120)).toBe(100)
    expect(ratePercent(-5)).toBe(0)
    expect(ratePercent('')).toBe(0)
  })
})
