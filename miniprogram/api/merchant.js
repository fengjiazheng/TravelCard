// 景区（商户）接口（文档 7.2.1 #17、#18）。游客可访问，不需要登录态。
const { get } = require('../utils/request')

/**
 * GET /merchants?keyword&region&top → {list[{id, name, tier, regionName, benefitType, benefitDesc}], regions[{name, count}]}
 * 参数值为 undefined / '' 的不发送；响应兼容数组形态（此时 regions 为空数组）。
 */
function getMerchants(params) {
  const p = params || {}
  const q = {}
  ;['keyword', 'region', 'top'].forEach((k) => {
    const v = p[k]
    if (v !== undefined && v !== null && v !== '') q[k] = v
  })
  return get('/merchants', q).then((data) => {
    if (Array.isArray(data)) return { list: data, regions: [] }
    const d = data || {}
    return {
      list: Array.isArray(d.list) ? d.list : [],
      regions: Array.isArray(d.regions) ? d.regions : [],
    }
  })
}

/** GET /merchants/{id} → 商户字段 + benefit{benefitType, limitPerDay, limitPerYear, excludeDates, benefitDesc} + openTime, address, phone, lng, lat；1001（已停用） */
function getMerchant(id) {
  return get('/merchants/' + id)
}

module.exports = { getMerchants, getMerchant }
