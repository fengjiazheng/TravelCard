// 卡产品接口（文档 7.2.1 #2、#3）。游客可访问，不需要登录态。
const { get } = require('../utils/request')

/** GET /products → list[{id, productName, benefitDesc, validDays, prices[{channelType, price, note, soldOut}]}] */
function getProducts() {
  return get('/products').then((data) => {
    if (Array.isArray(data)) return data
    return (data && Array.isArray(data.list)) ? data.list : []
  })
}

/** GET /products/{id} → 产品字段 + prices[] + merchants[] + usageRules + refundRuleText */
function getProduct(id) {
  return get('/products/' + id)
}

module.exports = { getProducts, getProduct }
