// 通用格式化（纯函数，可用 node 直接跑测试：node miniprogram/tests/format.test.js）
function formatMoney(amount) {
  if (amount === null || amount === undefined || amount === '') return '¥0.00'
  const n = typeof amount === 'number' ? amount : Number(amount)
  if (Number.isNaN(n)) return String(amount)
  const neg = n < 0
  const abs = Math.abs(n)
  const fixed = abs.toFixed(2)
  const parts = fixed.split('.')
  parts[0] = parts[0].replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return (neg ? '−¥' : '¥') + parts.join('.')
}

function formatDateTime(value) {
  return value ? String(value).slice(0, 16) : ''
}

function maskCardNo(cardNo) {
  if (!cardNo) return ''
  return cardNo.length <= 4 ? cardNo : '…' + cardNo.slice(-4)
}

module.exports = { formatMoney, formatDateTime, maskCardNo }
