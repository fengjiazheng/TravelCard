// 兑换码激活（文档 7.2.1 #19）。自动带 requestId。
const { post } = require('../utils/request')
const { newRequestId } = require('../common/uuid')

/**
 * POST /redeem {code（12 位）} → {card{cardId, cardNo, status=0, expireDate, realnameDeadline}, productName?, redeemExpireTime?}
 * 错误码：6001 码有误、6002 已被使用、6003 已过期、6004 已作废。
 */
function redeem(code) {
  return post('/redeem', { code, requestId: newRequestId() })
}

module.exports = { redeem }
