// 全局枚举与状态文案（文档 1.5）。对外文案一律取这里的名称，各页不自行翻译、不散落魔法数字。
// 纯常量 + 纯函数，无 wx 依赖。

/** 卡状态 t_card.status */
const CARD_STATUS = {
  PENDING_REALNAME: 0, // 待实名
  ACTIVE: 1, // 有效
  EXPIRED: 2, // 已过期
  FROZEN: 3, // 已冻结
  REFUNDED: 4, // 已退款
  REVIEWING: 5, // 审核中（学生卡；verify_status=2 展示为「审核不通过」）
  VOID: 6, // 已作废
}

const CARD_STATUS_NAMES = {
  0: '待实名',
  1: '有效',
  2: '已过期',
  3: '已冻结',
  4: '已退款',
  5: '审核中',
  6: '已作废',
}

/** 卡状态文案：审核中且学生证被驳回（verifyStatus=2）展示为「审核不通过」；未知 → '未知'。 */
function cardStatusLabel(status, verifyStatus) {
  const s = Number(status)
  if (s === CARD_STATUS.REVIEWING && Number(verifyStatus) === 2) return '审核不通过'
  return Object.prototype.hasOwnProperty.call(CARD_STATUS_NAMES, s) ? CARD_STATUS_NAMES[s] : '未知'
}

/** 卡状态对应的标签色类（app.wxss 全局类）：有效绿 / 待实名·审核中橙 / 冻结·退款·作废·审核不通过红 / 其他蓝。 */
function cardStatusTag(status, verifyStatus) {
  const s = Number(status)
  if (s === CARD_STATUS.REVIEWING && Number(verifyStatus) === 2) return 'tag-red'
  if (s === CARD_STATUS.ACTIVE) return 'tag-green'
  if (s === CARD_STATUS.PENDING_REALNAME || s === CARD_STATUS.REVIEWING) return 'tag-orange'
  if (s === CARD_STATUS.FROZEN || s === CARD_STATUS.REFUNDED || s === CARD_STATUS.VOID) return 'tag-red'
  return 'tag'
}

/** 销售渠道 channel_type：1 工会 ｜ 2 市民 ｜ 3 学生 */
const CHANNEL_TYPE_NAMES = { 1: '工会', 2: '市民', 3: '学生' }

/** 核销方式 t_verify_record.verify_type */
const VERIFY_TYPE_NAMES = { 1: '扫码', 2: '手输卡号', 3: '后台补录' }

/** 核销记录状态 t_verify_record.status */
const RECORD_STATUS_NAMES = { 1: '有效', 2: '已撤销' }

/** 退款类型 t_order_ext.refund_type */
const REFUND_TYPE_NAMES = {
  0: '无',
  1: '系统自动·未实名超期',
  2: '系统自动·学生证驳回后 7 天未选',
  3: '用户选择·学生证驳回后选退款',
  4: '客服受理的例外',
}

/** 退款状态 t_order_ext.refund_status */
const REFUND_STATUS_NAMES = {
  0: '无',
  1: '客服受理中',
  2: '待财务审核',
  3: '待打款',
  4: '已退款',
  5: '已驳回',
}

/** 权益类型 benefit_type */
const BENEFIT_TYPE_NAMES = { 1: '免首道门票', 2: '折扣', 3: '免费体验' }

/** 卡来源 t_card.source_type */
const SOURCE_TYPE_NAMES = { 1: '个人自购', 2: '兑换码', 3: '批量开卡' }

/** 学生证核验 t_card_holder.verify_status：0 待审 ｜ 1 通过 ｜ 2 驳回 */
const VERIFY_STATUS_NAMES = { 0: '待审核', 1: '通过', 2: '驳回' }

/** 删除申请 t_card_holder.delete_status：0 正常 ｜ 1 删除申请中 ｜ 2 已删除 */
const DELETE_STATUS_NAMES = { 0: '正常', 1: '删除申请中', 2: '已删除' }

/** 订单主表状态 t_order.status（脚手架现有流程）：0 待支付 ｜ 1 已支付 ｜ 2 已关闭 ｜ 3 已退款 */
const ORDER_STATUS_NAMES = { 0: '待支付', 1: '已支付', 2: '已关闭', 3: '已退款' }

/** 客服电话占位：上线前替换为真实号码 */
const SERVICE_PHONE = '0353-0000000'
const SERVICE_HOURS = '工作日 9:00—18:00'

/** 按枚举表取名称，取不到返回 fallback（默认 '—'）。 */
function enumName(table, key, fallback) {
  if (key === undefined || key === null || key === '') return fallback === undefined ? '—' : fallback
  return Object.prototype.hasOwnProperty.call(table, Number(key)) ? table[Number(key)] : (fallback === undefined ? '—' : fallback)
}

module.exports = {
  CARD_STATUS,
  CARD_STATUS_NAMES,
  cardStatusLabel,
  cardStatusTag,
  CHANNEL_TYPE_NAMES,
  VERIFY_TYPE_NAMES,
  RECORD_STATUS_NAMES,
  REFUND_TYPE_NAMES,
  REFUND_STATUS_NAMES,
  BENEFIT_TYPE_NAMES,
  SOURCE_TYPE_NAMES,
  VERIFY_STATUS_NAMES,
  DELETE_STATUS_NAMES,
  ORDER_STATUS_NAMES,
  SERVICE_PHONE,
  SERVICE_HOURS,
  enumName,
}
