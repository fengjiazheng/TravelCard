// UUID v4（文档 7.1 幂等约定：所有写接口带 requestId）。幂等键不需要密码学随机，用 Math.random 即可。
// 纯函数，无 wx 依赖，node 可直接 require 做单测。
function newRequestId() {
  let out = ''
  for (let i = 0; i < 32; i++) {
    const r = (Math.random() * 16) | 0
    if (i === 12) {
      out += '4' // 版本位
    } else if (i === 16) {
      out += ((r & 3) | 8).toString(16) // 变体位 10xx
    } else {
      out += r.toString(16)
    }
    // 8-4-4-4-12：在第 8、12、16、20 个十六进制位后加连字符
    if (i === 7 || i === 11 || i === 15 || i === 19) out += '-'
  }
  return out
}

module.exports = { newRequestId }
