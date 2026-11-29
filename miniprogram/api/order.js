// 订单接口（文档 7.2.1 #4、#6、#7、#8、#9）。写接口自动带 UUID 幂等键 requestId（7.1 幂等约定）。
const { get, post } = require('../utils/request')
const { newRequestId } = require('../common/uuid')

/**
 * POST /orders → {orderNo, payAmount}
 * 自动带 noRefundConfirmed=true（页面必须在勾选「卡开出后不支持退款」后才调用）与 requestId。
 * 错误码：1001、4001（一证超限预检）、5002（库存不足）。
 */
function createOrder(params) {
  const p = params || {}
  const body = {
    productId: p.productId,
    priceRuleId: p.priceRuleId,
    qty: p.qty,
    noRefundConfirmed: true,
    requestId: newRequestId(),
  }
  if (p.invoiceType) body.invoiceType = p.invoiceType
  if (p.invoiceTitle) body.invoiceTitle = p.invoiceTitle
  if (p.invoiceTaxNo) body.invoiceTaxNo = p.invoiceTaxNo
  return post('/orders', body)
}

/** GET /orders?status=all|pending_realname|pending|refunded → {list, total, pageNo, pageSize} */
function getOrders(params) {
  const p = params || {}
  const q = {}
  if (p.status) q.status = p.status
  q.pageNo = p.pageNo || 1
  q.pageSize = p.pageSize || 20
  return get('/orders', q).then((data) => {
    const d = data || {}
    return {
      list: Array.isArray(d.list) ? d.list : [],
      total: typeof d.total === 'number' ? d.total : (Array.isArray(d.list) ? d.list.length : 0),
      pageNo: d.pageNo || q.pageNo,
      pageSize: d.pageSize || q.pageSize,
    }
  })
}

/** GET /orders/{no} → 订单 + cards[{cardId, cardNo, status, expireDate}] + refund{...} + invoice */
function getOrder(orderNo) {
  return get('/orders/' + orderNo)
}

/** POST /orders/{no}/refund-apply {reason（5~200 字）} → refundStatus=1（已转客服受理）；5004 / 5005 */
function refundApply(orderNo, reason) {
  return post('/orders/' + orderNo + '/refund-apply', { reason, requestId: newRequestId() })
}

/** POST /orders/{no}/diff-pay（学生证审核不通过的原订单）→ {orderNo, payAmount}；1001 */
function diffPay(orderNo) {
  return post('/orders/' + orderNo + '/diff-pay', { requestId: newRequestId() })
}

module.exports = { createOrder, getOrders, getOrder, refundApply, diffPay }
