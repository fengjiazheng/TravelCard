// 卡与动态码接口（文档 7.2.1 #12~#16）。renewCard 自动带 requestId。
const { get, post } = require('../utils/request')
const { newRequestId } = require('../common/uuid')

/** GET /cards → list[{cardId, cardNo, productName, status, statusName, holderMask, startDate, expireDate, verifyCount}]（返回数组） */
function listCards() {
  return get('/cards').then((data) => {
    if (Array.isArray(data)) return data
    return data && Array.isArray(data.list) ? data.list : []
  })
}

/** GET /cards/{id} → {status, expireDate, verifyCount, benefits[], canRenew, needRealname, realnameDeadline, ...} */
function getCard(cardId) {
  return get('/cards/' + cardId)
}

/**
 * GET /cards/{id}/code → {cardNo, dynamicCode, expireAt（unix 秒）, holderMask, holderName, cardNoTail, expireDate, status}
 * 脱敏姓名统一为 holderMask（接口若只给 holderName 则复制一份，两个字段都保留）。
 * 错误码：3004 / 3011 / 3003 / 3002 / 3013 / 3012 / 3014。
 */
function getCardCode(cardId) {
  return get('/cards/' + cardId + '/code', undefined, { timeout: 5000 }).then((data) => {
    const d = data || {}
    if (!d.holderMask && d.holderName) d.holderMask = d.holderName
    if (!d.holderName && d.holderMask) d.holderName = d.holderMask
    if (!d.cardNoTail && d.cardNo) d.cardNoTail = String(d.cardNo).slice(-4)
    return d
  })
}

/** GET /cards/{id}/records?pageNo&pageSize → {list[{merchantName, verifyTime, verifyType, status}], total, summary{totalCount, merchantCount, remainThisYear}} */
function getCardRecords(cardId, params) {
  const p = params || {}
  return get('/cards/' + cardId + '/records', { pageNo: p.pageNo || 1, pageSize: p.pageSize || 20 }).then((data) => {
    const d = data || {}
    return {
      list: Array.isArray(d.list) ? d.list : [],
      total: typeof d.total === 'number' ? d.total : 0,
      summary: d.summary || {},
    }
  })
}

/** POST /cards/{id}/renew → {orderNo, payAmount, previewExpireDate}；1001（该卡不可续费） */
function renewCard(cardId) {
  return post('/cards/' + cardId + '/renew', { requestId: newRequestId() })
}

/** 默认卡：有效（status=1）里 expireDate 最早的；没有有效卡返回第一张；空数组 / 非数组返回 null。纯函数。 */
function pickDefaultCard(cards) {
  if (!Array.isArray(cards) || !cards.length) return null
  const active = cards.filter((c) => c && Number(c.status) === 1)
  if (!active.length) return cards[0]
  let best = active[0]
  for (let i = 1; i < active.length; i++) {
    const a = String(active[i].expireDate || '9999-12-31')
    const b = String(best.expireDate || '9999-12-31')
    if (a < b) best = active[i]
  }
  return best
}

module.exports = { listCards, getCard, getCardCode, getCardRecords, renewCard, pickDefaultCard }
