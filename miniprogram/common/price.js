// 金额与价格规则工具（纯函数，无 wx 依赖）。
// 接口金额是字符串两位小数（文档 7.1）；所有运算都用「分」做整数运算，不用 parseFloat 直接乘。

/** 字符串 / 数字金额 → 整数分。'98.00' → 9800；98 → 9800；'0.01' → 1；空值 → 0。 */
function toCents(amount) {
  if (amount === null || amount === undefined || amount === '') return 0
  if (typeof amount === 'number') {
    if (!isFinite(amount)) return 0
    return Math.round(amount * 100)
  }
  const s = String(amount).trim().replace(/,/g, '')
  const m = /^([+-]?)(\d+)(?:\.(\d+))?$/.exec(s)
  if (!m) return 0
  const sign = m[1] === '-' ? -1 : 1
  const intPart = parseInt(m[2], 10)
  let frac = m[3] || ''
  // 小数补齐到 3 位，第 3 位四舍五入到分
  frac = (frac + '000').slice(0, 3)
  let cents = intPart * 100 + Math.round(parseInt(frac, 10) / 10)
  if (cents < 0) cents = 0
  return sign * cents
}

/** 整数分 → '98.00' 字符串（负数 '-98.00'）。 */
function centsToYuan(cents) {
  const n = Math.round(Number(cents) || 0)
  const sign = n < 0 ? '-' : ''
  const abs = Math.abs(n)
  const yuan = Math.floor(abs / 100)
  const fen = abs % 100
  return sign + yuan + '.' + (fen < 10 ? '0' + fen : String(fen))
}

/** 实付金额 = 单价 × 数量（都是字符串金额）。calcPayAmount('98.00', 2) → '196.00' */
function calcPayAmount(price, qty) {
  const q = Math.max(0, Math.floor(Number(qty) || 0))
  return centsToYuan(toCents(price) * q)
}

/** 工会（channelType=1）价格规则里价格最低的一条（返回原对象），没有则 null。 */
function unionLowestPrice(prices) {
  const union = (Array.isArray(prices) ? prices : []).filter((p) => p && Number(p.channelType) === 1)
  if (!union.length) return null
  let best = union[0]
  for (let i = 1; i < union.length; i++) {
    if (toCents(union[i].price) < toCents(best.price)) best = union[i]
  }
  return best
}

/** 价格规则 id 的字段名文档没写：兼容 id / priceRuleId / ruleId。取不到返回 ''。 */
function priceRuleIdOf(rule) {
  if (!rule || typeof rule !== 'object') return ''
  const v = rule.id !== undefined && rule.id !== null ? rule.id : (rule.priceRuleId !== undefined && rule.priceRuleId !== null ? rule.priceRuleId : rule.ruleId)
  return v === undefined || v === null ? '' : v
}

/**
 * 在 prices[] 里找价格规则：先按 priceRuleId（id / priceRuleId / ruleId 兼容）精确匹配，
 * 找不到再按 channelType 取第一条，再找不到返回 null。
 */
function findPriceRule(prices, priceRuleId, channelType) {
  const list = Array.isArray(prices) ? prices.filter((p) => p && typeof p === 'object') : []
  const hasId = priceRuleId !== undefined && priceRuleId !== null && priceRuleId !== ''
  if (hasId) {
    const wanted = String(priceRuleId)
    const byId = list.find((p) => String(priceRuleIdOf(p)) === wanted)
    if (byId) return byId
  }
  const hasType = channelType !== undefined && channelType !== null && channelType !== ''
  if (hasType) {
    const byType = list.find((p) => Number(p.channelType) === Number(channelType))
    if (byType) return byType
  }
  return null
}

/** 取某个渠道类型的价格规则（取不到 null）。 */
function priceOfChannel(prices, channelType) {
  return findPriceRule(prices, '', channelType)
}

module.exports = { toCents, centsToYuan, calcPayAmount, unionLowestPrice, findPriceRule, priceRuleIdOf, priceOfChannel }
