import { describe, expect, it } from 'vitest'
import { ApiError, NET_ERROR, TIMEOUT_ERROR } from '../../api/http'
import {
  SERVICE_PHONE,
  benefitText,
  cardStatusTagClass,
  cardStatusText,
  classifyApiError,
  failCauseRows,
  formatTimeOnly,
  holderText,
  isNetworkError,
  itemIncludedText,
  itemRecordId,
  isValidObjectionReason,
  itemTypeText,
  otherCommonCauses,
  recordStatusText,
  remainText,
  statementStatusText,
  surnameOf,
  verifyFailGuide,
  verifyRoleText,
  verifyTypeText,
} from '../verify-status'

describe('状态文案', () => {
  it('卡状态', () => {
    expect(cardStatusText(0)).toBe('待实名')
    expect(cardStatusText(1)).toBe('有效')
    expect(cardStatusText(2)).toBe('已过期')
    expect(cardStatusText(3)).toBe('已冻结')
    expect(cardStatusText(4)).toBe('已退款')
    expect(cardStatusText(5)).toBe('审核中')
    expect(cardStatusText(5, 2)).toBe('审核不通过')
    expect(cardStatusText(6)).toBe('已作废')
    expect(cardStatusText(null)).toBe('—')
  })
  it('卡状态标签颜色', () => {
    expect(cardStatusTagClass(1)).toBe('g')
    expect(cardStatusTagClass(3)).toBe('r')
    expect(cardStatusTagClass(5, 2)).toBe('r')
    expect(cardStatusTagClass(0)).toBe('a')
  })
  it('核销方式 / 记录状态 / 结算单状态 / 明细类型 / 角色', () => {
    expect(verifyTypeText(1)).toBe('扫码')
    expect(verifyTypeText(2)).toBe('手输卡号')
    expect(verifyTypeText(3)).toBe('后台补录')
    expect(recordStatusText(1)).toBe('有效')
    expect(recordStatusText(2)).toBe('已撤销')
    expect(statementStatusText(0)).toBe('草稿')
    expect(statementStatusText(1)).toBe('待确认')
    expect(statementStatusText(2)).toBe('已确认')
    expect(statementStatusText(3)).toBe('已付款')
    expect(statementStatusText(4)).toBe('有异议')
    expect(statementStatusText(1, '自定义')).toBe('自定义')
    expect(itemTypeText(1)).toBe('核销明细')
    expect(itemTypeText(2)).toBe('红字冲减')
    expect(itemTypeText(3)).toBe('封顶核减')
    expect(verifyRoleText(1)).toBe('检票员')
    expect(verifyRoleText(2)).toBe('景区管理员')
  })
})

describe('surnameOf', () => {
  it('单姓', () => {
    expect(surnameOf('张*')).toBe('张')
    expect(surnameOf('张 *')).toBe('张')
    expect(surnameOf('王＊')).toBe('王')
  })
  it('复姓保留两字', () => {
    expect(surnameOf('欧阳*')).toBe('欧阳')
    expect(surnameOf('司马 *')).toBe('司马')
  })
  it('空值', () => {
    expect(surnameOf('')).toBe('')
    expect(surnameOf(null)).toBe('')
    expect(surnameOf('*')).toBe('')
  })
})

describe('remainText', () => {
  it('null → 不限；数字 → 剩余 N 次', () => {
    expect(remainText(null)).toBe('不限')
    expect(remainText(undefined)).toBe('不限')
    expect(remainText(3)).toBe('剩余 3 次')
  })
})

describe('holderText / benefitText', () => {
  it('holderText 优先 holderMask，缺失用 holderName', () => {
    expect(holderText({ holderMask: '张*', holderName: '李*' })).toBe('张*')
    expect(holderText({ holderName: '李*' })).toBe('李*')
    expect(holderText(null)).toBe('')
  })
  it('benefitText 字符串直接用；对象拼成「免首道门票，每日 1 次」；后端已带次数的不重复、中点换逗号', () => {
    expect(benefitText({ benefit: '免首道门票' })).toBe('免首道门票')
    expect(benefitText({ benefit: { text: '免首道门票', limitPerDay: 1 } })).toBe('免首道门票，每日 1 次')
    expect(benefitText({ benefit: { text: '折扣', limitPerDay: 0 } })).toBe('折扣')
    expect(benefitText({ benefit: { text: '免首道门票 · 每日 1 次', limitPerDay: 1 } })).toBe('免首道门票，每日 1 次')
    expect(benefitText({ benefit: '免首道门票 · 每日 1 次' })).toBe('免首道门票，每日 1 次')
    expect(benefitText({ benefit: null })).toBe('')
    expect(benefitText(null)).toBe('')
  })
})

describe('verifyFailGuide（4.5.7）', () => {
  it('每个业务码都是「原因 + 下一步」，且不带错误码数字、不带中点', () => {
    for (const code of [3006, 3005, 3001, 3003, 3007, 3008, 3009, 3010, 3002, 3004, 3011, 4003, 3012, 3013, 3014, 2002, 2004]) {
      const g = verifyFailGuide(code)
      expect(g.text.length).toBeGreaterThan(0)
      expect(g.guide.length).toBeGreaterThan(0)
      expect(g.text).not.toContain(String(code))
      expect(g.guide).not.toContain(String(code))
      expect(g.text).not.toContain('·')
      expect(g.guide).not.toContain('·')
    }
    expect(verifyFailGuide(3007).text).toBe('今日已在本景区核销过')
    expect(verifyFailGuide(3007).guide).toContain('请勿重复放行')
    expect(verifyFailGuide(4003).guide).toContain('补差价或退款')
    expect(verifyFailGuide(3014).guide).toContain('工会经办人')
    expect(verifyFailGuide(3003).guide).toContain('续费')
  })
  it('客服电话是常量：没给号码时提示找运营，不出现占位号码；给了号码就拼进提示', () => {
    expect(SERVICE_PHONE).toBe('')
    expect(verifyFailGuide(3002).text).toBe('该卡已冻结，请联系客服')
    expect(verifyFailGuide(3002).guide).toBe('请联系运营')
    for (const code of [3002, 3012, 3013, 3014]) {
      expect(verifyFailGuide(code).guide).not.toContain('XXXX')
      expect(verifyFailGuide(code).guide).not.toContain('0353')
    }
  })
  it('超时 / 网络错误 → 网络异常指引，不是核销失败', () => {
    expect(verifyFailGuide(TIMEOUT_ERROR).text).toContain('网络异常')
    expect(verifyFailGuide(NET_ERROR).guide).toContain('纸质登记表')
  })
  it('未知错误码给通用指引', () => {
    expect(verifyFailGuide(9999).text).toBe('核销未完成')
    expect(verifyFailGuide(undefined).guide).toContain('联系运营')
  })
  it('otherCommonCauses 排除当前错误码；failCauseRows 覆盖全表', () => {
    const rows = otherCommonCauses(3007, 4)
    expect(rows).toHaveLength(4)
    expect(rows.some((r) => r.code === 3007)).toBe(false)
    expect(failCauseRows().map((r) => r.code)).toContain(2004)
    expect(failCauseRows().find((r) => r.code === 3006)?.cause).toBe('动态码过期')
  })
})

describe('classifyApiError', () => {
  it('超时 / 网络错误 → network', () => {
    expect(classifyApiError(new ApiError(TIMEOUT_ERROR, 'x')).kind).toBe('network')
    expect(classifyApiError(new ApiError(NET_ERROR, 'x')).kind).toBe('network')
    expect(isNetworkError(new ApiError(TIMEOUT_ERROR, 'x'))).toBe(true)
    expect(isNetworkError(new ApiError(3007, 'x'))).toBe(false)
  })
  it('2004 → 改密；2001 → 登录；9001 → 系统繁忙', () => {
    expect(classifyApiError(new ApiError(2004, '请先修改初始密码')).kind).toBe('mustChangePwd')
    expect(classifyApiError(new ApiError(2001, 'x')).kind).toBe('unauthorized')
    expect(classifyApiError(new ApiError(9001, '系统繁忙')).kind).toBe('busy')
  })
  it('3001 在手输页留在本页，在扫码页进失败页', () => {
    expect(classifyApiError(new ApiError(3001, '卡号有误'), { cardNotFoundStays: true })).toEqual({ kind: 'stay', msg: '卡号有误' })
    expect(classifyApiError(new ApiError(3001, '卡号有误')).kind).toBe('fail')
  })
  it('2002 → forbidden；其它业务码 → fail 带 code + msg', () => {
    expect(classifyApiError(new ApiError(2002, '账号已停用')).kind).toBe('forbidden')
    expect(classifyApiError(new ApiError(3007, '今日已在本景区核销过（09:12）'))).toEqual({ kind: 'fail', code: 3007, msg: '今日已在本景区核销过（09:12）' })
  })
  it('非 ApiError → 系统繁忙', () => {
    expect(classifyApiError(new Error('boom')).kind).toBe('busy')
  })
})

describe('结算明细辅助', () => {
  it('formatTimeOnly', () => {
    expect(formatTimeOnly('2026-11-26 09:12:33')).toBe('09:12')
    expect(formatTimeOnly('abc')).toBe('abc')
    expect(formatTimeOnly(null)).toBe('')
  })
  it('itemRecordId：核销明细取 recordId / id，其它类型为 null', () => {
    expect(itemRecordId({ recordId: 88123, itemType: 1 })).toBe(88123)
    expect(itemRecordId({ id: 5, itemType: 1 })).toBe(5)
    expect(itemRecordId({ id: 5, itemType: 2 })).toBeNull()
    expect(itemRecordId({ itemType: 1 })).toBeNull()
  })
  it('itemIncludedText：核销明细 是；红字冲减 / settleExclude=1 否；封顶核减 —', () => {
    expect(itemIncludedText({ itemType: 1 })).toBe('是')
    expect(itemIncludedText({ itemType: 1, settleExclude: 1 })).toBe('否')
    expect(itemIncludedText({ itemType: 2 })).toBe('否')
    expect(itemIncludedText({ itemType: 3 })).toBe('—')
    expect(itemIncludedText(undefined)).toBe('—')
  })
  it('isValidObjectionReason：5~200 字', () => {
    expect(isValidObjectionReason('四个字')).toBe(false)
    expect(isValidObjectionReason('这是五个字')).toBe(true)
    expect(isValidObjectionReason('a'.repeat(200))).toBe(true)
    expect(isValidObjectionReason('a'.repeat(201))).toBe(false)
    expect(isValidObjectionReason('   ')).toBe(false)
  })
})
