/** 输入校验（纯函数） */

/** 手机号 11 位、1 开头 */
export function isValidMobile(m: string): boolean {
  return /^1\d{10}$/.test(m.trim())
}

/** 短信验证码 6 位数字 */
export function isValidSmsCode(code: string): boolean {
  return /^\d{6}$/.test(code.trim())
}

/** 税号：15 / 18 / 20 位数字或大写字母 */
export function isValidTaxNo(taxNo: string): boolean {
  const s = taxNo.trim().toUpperCase()
  return /^[0-9A-Z]{15}$/.test(s) || /^[0-9A-Z]{18}$/.test(s) || /^[0-9A-Z]{20}$/.test(s)
}

/** 卡量：1~200000 的整数 */
export function isValidQty(n: number): boolean {
  return Number.isInteger(n) && n >= 1 && n <= 200000
}

/** 邀请码掩码：前 2 位 + **** + 后 2 位 */
export function maskInviteCode(code: string): string {
  if (!code) return ''
  if (code.length <= 4) return code
  return `${code.slice(0, 2)}****${code.slice(-2)}`
}
