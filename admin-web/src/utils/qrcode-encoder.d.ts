/** qrcode-encoder.js 的类型（算法复制自小程序，见文件头注释） */

export type QrEcc = 'L' | 'M' | 'Q' | 'H'

export interface QrMatrix {
  version: number
  /** 边长（模块数）= version × 4 + 17 */
  size: number
  mask: number
  ecc: QrEcc
  /** modules[y][x]：1 深色 0 浅色 */
  modules: number[][]
  isFunction: boolean[][]
  codewords: number[]
  data: number[]
}

export function encode(text: string, opts?: { ecc?: QrEcc }): QrMatrix
export function utf8Encode(str: string): number[]
export function byteCapacity(version: number, ecc: QrEcc): number
export function dataCodewordCount(version: number, ecc: QrEcc): number
export function eccCodewordCount(version: number, ecc: QrEcc): number
export const DATA_BLOCKS: Record<QrEcc, Array<null | Array<[number, number]>>>
export const TOTAL_CODEWORDS: number[]
export const ALIGNMENT_POSITIONS: Array<number[]>
export const ECC_FORMAT_BITS: Record<QrEcc, number>
export function gfMul(a: number, b: number): number
export const EXP: number[]
export const LOG: number[]
