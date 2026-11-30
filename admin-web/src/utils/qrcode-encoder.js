// 纯 JS QR Code 编码器 —— ISO/IEC 18004 Model 2，Byte 模式，版本 1~10 自动选择，纠错等级 L / M / Q / H。
// 复制自 miniprogram/components/qrcode/qrcode-encoder.js（算法一字未改，只把 module.exports 换成 ESM export），
// 给后台「工会入口二维码」用（第五轮 C）。不依赖 npm；类型见同目录 qrcode-encoder.d.ts。
//
// 实现要点：Reed-Solomon（GF(256)，本原多项式 0x11D）、8 种 mask 全部评估取罚分最低、
// 格式信息 BCH(15,5)（掩码 0x5412）、版本 ≥ 7 的版本信息 BCH(18,6)（掩码 0x1C25）、zigzag 放置跳过第 6 列。

// ---------- GF(256) ----------
const EXP = new Array(512)
const LOG = new Array(256)
;(function initGf() {
  let x = 1
  for (let i = 0; i < 255; i++) {
    EXP[i] = x
    LOG[x] = i
    x <<= 1
    if (x & 0x100) x ^= 0x11D
  }
  for (let i = 255; i < 512; i++) EXP[i] = EXP[i - 255]
})()

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0
  return EXP[LOG[a] + LOG[b]]
}

// ---------- 版本表（1~10，标准表）----------
const MAX_VERSION = 10
const MIN_VERSION = 1
// 每个版本的总码字数
const TOTAL_CODEWORDS = [0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346]
// 格式信息里的纠错等级指示位：L=01 M=00 Q=11 H=10
const ECC_FORMAT_BITS = { L: 1, M: 0, Q: 3, H: 2 }
// 每块纠错码字数（下标 = 版本）
const ECC_PER_BLOCK = {
  L: [0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18],
  M: [0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26],
  Q: [0, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24],
  H: [0, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28],
}
// 数据块结构 [块数, 每块数据码字数]（下标 = 版本）
const DATA_BLOCKS = {
  L: [null, [[1, 19]], [[1, 34]], [[1, 55]], [[1, 80]], [[1, 108]], [[2, 68]], [[2, 78]], [[2, 97]], [[2, 116]], [[2, 68], [2, 69]]],
  M: [null, [[1, 16]], [[1, 28]], [[1, 44]], [[2, 32]], [[2, 43]], [[4, 27]], [[4, 31]], [[2, 38], [2, 39]], [[3, 36], [2, 37]], [[4, 43], [1, 44]]],
  Q: [null, [[1, 13]], [[1, 22]], [[2, 17]], [[2, 24]], [[2, 15], [2, 16]], [[4, 19]], [[2, 14], [4, 15]], [[4, 18], [2, 19]], [[4, 16], [4, 17]], [[6, 19], [2, 20]]],
  H: [null, [[1, 9]], [[1, 16]], [[2, 13]], [[4, 9]], [[2, 11], [2, 12]], [[4, 15]], [[4, 13], [1, 14]], [[4, 14], [2, 15]], [[4, 12], [4, 13]], [[6, 15], [2, 16]]],
}
// 校正图形中心位置（下标 = 版本）
const ALIGNMENT_POSITIONS = [null, [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50]]

function dataCodewordCount(version, ecc) {
  const blocks = DATA_BLOCKS[ecc][version]
  let n = 0
  for (let i = 0; i < blocks.length; i++) n += blocks[i][0] * blocks[i][1]
  return n
}

function eccCodewordCount(version, ecc) {
  return ECC_PER_BLOCK[ecc][version]
}

/** Byte 模式容量（字节）：数据码字 × 8 − 模式指示 4 位 − 字符计数（v1~9 为 8 位，v10 起 16 位）。 */
function byteCapacity(version, ecc) {
  const countBits = version <= 9 ? 8 : 16
  return Math.floor((dataCodewordCount(version, ecc) * 8 - 4 - countBits) / 8)
}

// ---------- UTF-8 ----------
function utf8Encode(str) {
  const out = []
  for (let i = 0; i < str.length; i++) {
    let cp = str.charCodeAt(i)
    if (cp >= 0xd800 && cp <= 0xdbff && i + 1 < str.length) {
      const lo = str.charCodeAt(i + 1)
      if (lo >= 0xdc00 && lo <= 0xdfff) {
        cp = 0x10000 + ((cp - 0xd800) << 10) + (lo - 0xdc00)
        i++
      }
    }
    if (cp < 0x80) out.push(cp)
    else if (cp < 0x800) out.push(0xc0 | (cp >> 6), 0x80 | (cp & 63))
    else if (cp < 0x10000) out.push(0xe0 | (cp >> 12), 0x80 | ((cp >> 6) & 63), 0x80 | (cp & 63))
    else out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 63), 0x80 | ((cp >> 6) & 63), 0x80 | (cp & 63))
  }
  return out
}

// ---------- 比特流 ----------
function appendBits(bits, value, len) {
  for (let i = len - 1; i >= 0; i--) bits.push((value >>> i) & 1)
}

/** 数据码字：模式 0100 + 字符计数 + UTF-8 字节 + 终止符 + 补齐位 + 填充字节 EC 11 交替。 */
function buildDataCodewords(bytes, version, ecc) {
  const cap = dataCodewordCount(version, ecc)
  const bits = []
  appendBits(bits, 4, 4)
  appendBits(bits, bytes.length, version <= 9 ? 8 : 16)
  for (let i = 0; i < bytes.length; i++) appendBits(bits, bytes[i], 8)
  appendBits(bits, 0, Math.min(4, cap * 8 - bits.length))
  if (bits.length % 8) appendBits(bits, 0, 8 - (bits.length % 8))
  const data = []
  for (let i = 0; i < bits.length; i += 8) {
    let v = 0
    for (let j = 0; j < 8; j++) v = (v << 1) | bits[i + j]
    data.push(v)
  }
  let pad = 0xec
  while (data.length < cap) {
    data.push(pad)
    pad ^= 0xec ^ 0x11
  }
  return data
}

// ---------- Reed-Solomon ----------
/** 生成多项式（低次项在前，gen[degree] === 1）：∏(x − α^i)，i = 0..degree−1。 */
function rsGenerator(degree) {
  let poly = [1]
  for (let i = 0; i < degree; i++) {
    const next = new Array(poly.length + 1)
    for (let k = 0; k < next.length; k++) next[k] = 0
    for (let j = 0; j < poly.length; j++) {
      next[j + 1] ^= poly[j]
      next[j] ^= gfMul(poly[j], EXP[i])
    }
    poly = next
  }
  return poly
}

const generatorCache = {}
function cachedGenerator(degree) {
  if (!generatorCache[degree]) generatorCache[degree] = rsGenerator(degree)
  return generatorCache[degree]
}

/** data × x^degree mod G(x) 的余数（最高次项在前，长度 = degree）。 */
function rsRemainder(data, degree) {
  const gen = cachedGenerator(degree)
  const rem = new Array(degree)
  for (let i = 0; i < degree; i++) rem[i] = 0
  for (let b = 0; b < data.length; b++) {
    const factor = data[b] ^ rem[0]
    for (let j = 0; j < degree - 1; j++) rem[j] = rem[j + 1]
    rem[degree - 1] = 0
    for (let j = 0; j < degree; j++) rem[j] ^= gfMul(gen[degree - 1 - j], factor)
  }
  return rem
}

/** 数据分块 → 每块算纠错码字 → 交织成总码字序列。 */
function addEccAndInterleave(data, version, ecc) {
  const blocks = DATA_BLOCKS[ecc][version]
  const eccLen = eccCodewordCount(version, ecc)
  const dataParts = []
  const eccParts = []
  let offset = 0
  let maxLen = 0
  for (let i = 0; i < blocks.length; i++) {
    const count = blocks[i][0]
    const size = blocks[i][1]
    for (let k = 0; k < count; k++) {
      const chunk = data.slice(offset, offset + size)
      offset += size
      if (chunk.length !== size) throw new Error('data codewords mismatch')
      dataParts.push(chunk)
      eccParts.push(rsRemainder(chunk, eccLen))
      if (size > maxLen) maxLen = size
    }
  }
  const out = []
  for (let i = 0; i < maxLen; i++) {
    for (let b = 0; b < dataParts.length; b++) if (i < dataParts[b].length) out.push(dataParts[b][i])
  }
  for (let i = 0; i < eccLen; i++) {
    for (let b = 0; b < eccParts.length; b++) out.push(eccParts[b][i])
  }
  return out
}

// ---------- 矩阵 ----------
function getBit(x, i) {
  return (x >>> i) & 1
}

function createMatrix(version, ecc) {
  const size = version * 4 + 17
  const modules = []
  const isFunction = []
  for (let y = 0; y < size; y++) {
    modules.push(new Array(size).fill(0))
    isFunction.push(new Array(size).fill(false))
  }
  const m = { version, ecc, size, modules, isFunction }

  m.setFunction = function (x, y, dark) {
    if (x < 0 || x >= size || y < 0 || y >= size) return
    modules[y][x] = dark ? 1 : 0
    isFunction[y][x] = true
  }
  const setFn = m.setFunction

  // 时序图形（先画，探测图形随后覆盖相交处）
  for (let i = 0; i < size; i++) {
    setFn(6, i, i % 2 === 0)
    setFn(i, 6, i % 2 === 0)
  }
  // 三个探测图形（7×7）+ 分隔符（1 模块白边，画成 9×9 区域裁剪）
  const drawFinder = function (cx, cy) {
    for (let dy = -4; dy <= 4; dy++) {
      for (let dx = -4; dx <= 4; dx++) {
        const dist = Math.max(Math.abs(dx), Math.abs(dy))
        setFn(cx + dx, cy + dy, dist !== 2 && dist !== 4)
      }
    }
  }
  drawFinder(3, 3)
  drawFinder(size - 4, 3)
  drawFinder(3, size - 4)
  // 校正图形（5×5），跳过与探测图形重合的三个角
  const pos = ALIGNMENT_POSITIONS[version]
  const n = pos.length
  for (let i = 0; i < n; i++) {
    for (let j = 0; j < n; j++) {
      if ((i === 0 && j === 0) || (i === 0 && j === n - 1) || (i === n - 1 && j === 0)) continue
      const ax = pos[i]
      const ay = pos[j]
      for (let dy = -2; dy <= 2; dy++) {
        for (let dx = -2; dx <= 2; dx++) {
          setFn(ax + dx, ay + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1)
        }
      }
    }
  }
  // 格式信息先按 mask 0 画一遍占位（标记为功能模块），选定 mask 后再覆盖
  drawFormat(m, 0)
  if (version >= 7) drawVersion(m)
  // 固定暗模块
  setFn(8, size - 8, true)
  return m
}

/** 格式信息（15 bit）：(纠错等级 2 bit + mask 3 bit) 做 BCH(15,5) 后与 0x5412 异或，画两份。 */
function drawFormat(m, mask) {
  const data = (ECC_FORMAT_BITS[m.ecc] << 3) | mask
  let rem = data
  for (let i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537)
  const bits = ((data << 10) | rem) ^ 0x5412
  const size = m.size
  const setFn = m.setFunction
  // 第一份：左上探测图形周围
  for (let i = 0; i <= 5; i++) setFn(8, i, getBit(bits, i))
  setFn(8, 7, getBit(bits, 6))
  setFn(8, 8, getBit(bits, 7))
  setFn(7, 8, getBit(bits, 8))
  for (let i = 9; i < 15; i++) setFn(14 - i, 8, getBit(bits, i))
  // 第二份：右上与左下
  for (let i = 0; i < 8; i++) setFn(size - 1 - i, 8, getBit(bits, i))
  for (let i = 8; i < 15; i++) setFn(8, size - 15 + i, getBit(bits, i))
  setFn(8, size - 8, true)
}

/** 版本信息（版本 ≥ 7，18 bit）：版本号 6 bit + BCH(18,6) 12 bit，掩码 0x1F25，画两份。 */
function drawVersion(m) {
  let rem = m.version
  for (let i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1f25)
  const bits = (m.version << 12) | rem
  const size = m.size
  const setFn = m.setFunction
  for (let i = 0; i < 18; i++) {
    const bit = getBit(bits, i)
    const a = size - 11 + (i % 3)
    const b = Math.floor(i / 3)
    setFn(a, b, bit)
    setFn(b, a, bit)
  }
}

/** 按 zigzag（两列一组、自右向左、跳过第 6 列）放置码字比特，功能模块跳过。 */
function placeCodewords(m, codewords) {
  const size = m.size
  const totalBits = codewords.length * 8
  let i = 0
  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5
    for (let vert = 0; vert < size; vert++) {
      for (let j = 0; j < 2; j++) {
        const x = right - j
        const upward = ((right + 1) & 2) === 0
        const y = upward ? size - 1 - vert : vert
        if (!m.isFunction[y][x] && i < totalBits) {
          m.modules[y][x] = getBit(codewords[i >>> 3], 7 - (i & 7))
          i++
        }
      }
    }
  }
}

function maskBit(mask, x, y) {
  switch (mask) {
    case 0:
      return (x + y) % 2 === 0
    case 1:
      return y % 2 === 0
    case 2:
      return x % 3 === 0
    case 3:
      return (x + y) % 3 === 0
    case 4:
      return (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0
    case 5:
      return ((x * y) % 2) + ((x * y) % 3) === 0
    case 6:
      return (((x * y) % 2) + ((x * y) % 3)) % 2 === 0
    case 7:
      return (((x + y) % 2) + ((x * y) % 3)) % 2 === 0
    default:
      throw new Error('bad mask')
  }
}

/** 对非功能模块做掩模（XOR，两次调用即还原）。 */
function applyMask(m, mask) {
  for (let y = 0; y < m.size; y++) {
    for (let x = 0; x < m.size; x++) {
      if (!m.isFunction[y][x] && maskBit(mask, x, y)) m.modules[y][x] ^= 1
    }
  }
}

function matchesPattern(line, start, pattern) {
  for (let i = 0; i < pattern.length; i++) {
    if (line[start + i] !== pattern[i]) return false
  }
  return true
}

const FINDER_LIKE_A = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0]
const FINDER_LIKE_B = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1]

function penaltyLine(line) {
  const len = line.length
  let score = 0
  // N1：连续同色 ≥ 5
  let runColor = line[0]
  let runLen = 1
  for (let i = 1; i < len; i++) {
    if (line[i] === runColor) {
      runLen++
    } else {
      if (runLen >= 5) score += 3 + (runLen - 5)
      runColor = line[i]
      runLen = 1
    }
  }
  if (runLen >= 5) score += 3 + (runLen - 5)
  // N3：类探测图形 1011101 一侧带 4 个浅色
  for (let i = 0; i + 11 <= len; i++) {
    if (matchesPattern(line, i, FINDER_LIKE_A) || matchesPattern(line, i, FINDER_LIKE_B)) score += 40
  }
  return score
}

/** 罚分（ISO 18004 附录）：N1=3 N2=3 N3=40 N4=10。 */
function penaltyScore(m) {
  const size = m.size
  const mods = m.modules
  let score = 0
  const col = new Array(size)
  for (let y = 0; y < size; y++) score += penaltyLine(mods[y])
  for (let x = 0; x < size; x++) {
    for (let y = 0; y < size; y++) col[y] = mods[y][x]
    score += penaltyLine(col)
  }
  // N2：2×2 同色
  for (let y = 0; y < size - 1; y++) {
    for (let x = 0; x < size - 1; x++) {
      const c = mods[y][x]
      if (mods[y][x + 1] === c && mods[y + 1][x] === c && mods[y + 1][x + 1] === c) score += 3
    }
  }
  // N4：暗模块比例偏离 50%
  let dark = 0
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) dark += mods[y][x]
  const k = Math.floor(Math.abs((dark * 100) / (size * size) - 50) / 5)
  score += k * 10
  return score
}

/**
 * 编码文本为 QR 矩阵。
 * @param {string} text 内容（按 UTF-8 编码，中文可用）
 * @param {{ecc?: 'L'|'M'|'Q'|'H'}} opts 纠错等级，默认 'M'
 * @returns {{version:number, size:number, mask:number, ecc:string, modules:number[][], isFunction:boolean[][], codewords:number[]}}
 */
function encode(text, opts) {
  const o = opts || {}
  const ecc = String(o.ecc || 'M').toUpperCase()
  if (!Object.prototype.hasOwnProperty.call(ECC_FORMAT_BITS, ecc)) throw new Error('unsupported ecc level: ' + ecc)
  const bytes = utf8Encode(text === undefined || text === null ? '' : String(text))
  let version = 0
  for (let v = MIN_VERSION; v <= MAX_VERSION; v++) {
    if (byteCapacity(v, ecc) >= bytes.length) {
      version = v
      break
    }
  }
  if (!version) {
    throw new Error('content too long: ' + bytes.length + ' bytes exceed version ' + MAX_VERSION + '-' + ecc + ' capacity ' + byteCapacity(MAX_VERSION, ecc))
  }
  const data = buildDataCodewords(bytes, version, ecc)
  const codewords = addEccAndInterleave(data, version, ecc)
  const m = createMatrix(version, ecc)
  placeCodewords(m, codewords)

  let mask = 0
  let minPenalty = Infinity
  for (let i = 0; i < 8; i++) {
    applyMask(m, i)
    drawFormat(m, i)
    const p = penaltyScore(m)
    if (p < minPenalty) {
      minPenalty = p
      mask = i
    }
    applyMask(m, i) // XOR 还原
  }
  applyMask(m, mask)
  drawFormat(m, mask)

  const modules = []
  const isFunction = []
  for (let y = 0; y < m.size; y++) {
    modules.push(m.modules[y].slice())
    isFunction.push(m.isFunction[y].slice())
  }
  return { version, size: m.size, mask, ecc, modules, isFunction, codewords, data }
}

export {
  encode,
  utf8Encode,
  byteCapacity,
  dataCodewordCount,
  eccCodewordCount,
  DATA_BLOCKS,
  TOTAL_CODEWORDS,
  ALIGNMENT_POSITIONS,
  ECC_FORMAT_BITS,
  gfMul,
  EXP,
  LOG,
}
