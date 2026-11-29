/** 输入校验（纯函数）。 */

/** 核销端账号：4~20 位字母数字 */
export function isValidAccount(account: string): boolean {
  return /^[A-Za-z0-9]{4,20}$/.test(account)
}

/** 核销端密码：8~20 位 */
export function isValidPasswordLength(pwd: string): boolean {
  return pwd.length >= 8 && pwd.length <= 20
}

/** 新密码（V1a / #24）：8~20 位，且同时包含字母和数字 */
export function isValidNewPassword(pwd: string): boolean {
  return /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(pwd)
}
