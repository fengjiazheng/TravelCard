// 订阅消息助手（文档附录 D.2）。
// 上线前在微信公众平台申请订阅消息模板后，把模板 id 填进 SUBSCRIBE_TEMPLATES 对应场景的数组里；
// 模板 id 为空的场景直接 resolve(false)，不会调起授权弹窗。
// 本模块永不 reject、永不阻断业务流程；模块顶层不引用 wx（node 单测要能 require）。
const SUBSCRIBE_TEMPLATES = {
  // 开卡成功通知：产品名称、支付时间、实名截止日、温馨提示（跳 U4）
  purchase: [],
  // 年卡激活通知 / 实名提醒：卡号后 4 位、有效期至 / 截止日（跳 U5 / U4）
  realname: [],
  // 兑换成功后引导实名（跳 U4）
  redeem: [],
  // 年卡到期提醒 / 续费成功通知（跳 U11 / U5）
  renew: [],
}

/**
 * 请求订阅消息授权。
 * @param {string} scene purchase | realname | redeem | renew
 * @returns {Promise<boolean>} 用户全部接受为 true；模板未配置、环境不支持、用户拒绝或出错都为 false
 */
function requestSubscribe(scene) {
  const tmplIds = SUBSCRIBE_TEMPLATES[scene]
  if (!tmplIds || !tmplIds.length) return Promise.resolve(false)
  if (typeof wx === 'undefined' || typeof wx.requestSubscribeMessage !== 'function') return Promise.resolve(false)
  return new Promise((resolve) => {
    try {
      wx.requestSubscribeMessage({
        tmplIds: tmplIds.slice(),
        success(res) {
          const accepted = tmplIds.every((id) => res && res[id] === 'accept')
          resolve(accepted)
        },
        fail() {
          resolve(false)
        },
      })
    } catch (e) {
      resolve(false)
    }
  })
}

module.exports = { SUBSCRIBE_TEMPLATES, requestSubscribe }
