// QR 编码器结构测试（Node 直接运行）：node miniprogram/tests/card-qrcode.test.js
// 不依赖编码器内部的放置逻辑：功能模块图、格式信息 BCH、版本信息、zigzag 读回、RS 校验子都独立实现一遍。
const assert = require('assert')
const enc = require('../components/qrcode/qrcode-encoder')

const ALIGN = [null, [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50]]
const ECC_BITS = { L: 1, M: 0, Q: 3, H: 2 }
// 剩余比特（填充位）：v1 为 0，v2~v6 为 7，v7~v10 为 0
function remainderBitsOf(version) {
  if (version === 1) return 0
  return version <= 6 ? 7 : 0
}

// ---------- 独立实现：GF(256) 乘法与 α 的幂 ----------
function gfMul(a, b) {
  let r = 0
  while (b > 0) {
    if (b & 1) r ^= a
    a <<= 1
    if (a & 0x100) a ^= 0x11d
    b >>= 1
  }
  return r
}
function alphaPow(e) {
  let r = 1
  e = ((e % 255) + 255) % 255
  for (let i = 0; i < e; i++) r = gfMul(r, 2)
  return r
}

// ---------- 独立实现：标准的功能模块布局 ----------
function expectedFunctionMap(version) {
  const size = version * 4 + 17
  const f = []
  for (let y = 0; y < size; y++) f.push(new Array(size).fill(false))
  const mark = (x, y) => {
    if (x >= 0 && x < size && y >= 0 && y < size) f[y][x] = true
  }
  const finders = [[3, 3], [size - 4, 3], [3, size - 4]]
  finders.forEach((c) => {
    for (let dy = -4; dy <= 4; dy++) for (let dx = -4; dx <= 4; dx++) mark(c[0] + dx, c[1] + dy)
  })
  for (let i = 0; i < size; i++) {
    mark(6, i)
    mark(i, 6)
  }
  const pos = ALIGN[version]
  for (let i = 0; i < pos.length; i++) {
    for (let j = 0; j < pos.length; j++) {
      if ((i === 0 && j === 0) || (i === 0 && j === pos.length - 1) || (i === pos.length - 1 && j === 0)) continue
      for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) mark(pos[i] + dx, pos[j] + dy)
    }
  }
  // 格式信息两份
  for (let i = 0; i <= 5; i++) mark(8, i)
  mark(8, 7)
  mark(8, 8)
  mark(7, 8)
  for (let i = 9; i < 15; i++) mark(14 - i, 8)
  for (let i = 0; i < 8; i++) mark(size - 1 - i, 8)
  for (let i = 8; i < 15; i++) mark(8, size - 15 + i)
  mark(8, size - 8) // 固定暗模块：第 8 列、第 size-8 行
  // 版本信息两份（v ≥ 7）
  if (version >= 7) {
    for (let i = 0; i < 18; i++) {
      const a = size - 11 + (i % 3)
      const b = Math.floor(i / 3)
      mark(a, b)
      mark(b, a)
    }
  }
  return f
}

// ---------- 独立实现：按 zigzag 读回码字 ----------
function readCodewords(q) {
  const size = q.size
  const f = expectedFunctionMap(q.version)
  const bits = []
  let right = size - 1
  while (right >= 1) {
    if (right === 6) right = 5 // 跳过第 6 列（时序图形），下一组从第 3 列开始
    for (let vert = 0; vert < size; vert++) {
      for (let j = 0; j < 2; j++) {
        const x = right - j
        const upward = ((right + 1) & 2) === 0
        const y = upward ? size - 1 - vert : vert
        if (!f[y][x]) bits.push(q.modules[y][x])
      }
    }
    right -= 2
  }
  const out = []
  for (let i = 0; i + 8 <= bits.length; i += 8) {
    let v = 0
    for (let j = 0; j < 8; j++) v = (v << 1) | bits[i + j]
    out.push(v)
  }
  return { codewords: out, remainderBits: bits.length % 8 }
}

function unmask(q) {
  const size = q.size
  const mods = []
  for (let y = 0; y < size; y++) {
    const row = []
    for (let x = 0; x < size; x++) row.push(q.modules[y][x])
    mods.push(row)
  }
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      if (q.isFunction[y][x]) continue
      let invert = false
      switch (q.mask) {
        case 0: invert = (x + y) % 2 === 0; break
        case 1: invert = y % 2 === 0; break
        case 2: invert = x % 3 === 0; break
        case 3: invert = (x + y) % 3 === 0; break
        case 4: invert = (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0; break
        case 5: invert = ((x * y) % 2) + ((x * y) % 3) === 0; break
        case 6: invert = (((x * y) % 2) + ((x * y) % 3)) % 2 === 0; break
        case 7: invert = (((x + y) % 2) + ((x * y) % 3)) % 2 === 0; break
        default: throw new Error('bad mask')
      }
      if (invert) mods[y][x] ^= 1
    }
  }
  return Object.assign({}, q, { modules: mods })
}

// ---------- 独立实现：解交织 + RS 校验子 ----------
function deInterleave(codewords, version, ecc) {
  const blocks = enc.DATA_BLOCKS[ecc][version]
  const eccLen = enc.eccCodewordCount(version, ecc)
  const parts = []
  let offset = 0
  blocks.forEach((b) => {
    for (let k = 0; k < b[0]; k++) parts.push({ size: b[1], data: [], ecc: [] })
  })
  const maxLen = Math.max.apply(null, parts.map((p) => p.size))
  for (let i = 0; i < maxLen; i++) {
    parts.forEach((p) => {
      if (i < p.size) p.data.push(codewords[offset++])
    })
  }
  for (let i = 0; i < eccLen; i++) {
    parts.forEach((p) => p.ecc.push(codewords[offset++]))
  }
  assert.strictEqual(offset, codewords.length, '交织码字数应与读回数一致')
  return parts
}

function syndromes(block) {
  const c = block.data.concat(block.ecc)
  const n = c.length
  const out = []
  for (let j = 0; j < block.ecc.length; j++) {
    let s = 0
    for (let k = 0; k < n; k++) s ^= gfMul(c[k], alphaPow((n - 1 - k) * j))
    out.push(s)
  }
  return out
}

function readFormatInfo(q, which) {
  const size = q.size
  let bits = 0
  const at = (x, y) => q.modules[y][x]
  const put = (i, v) => {
    bits |= v << i
  }
  if (which === 1) {
    for (let i = 0; i <= 5; i++) put(i, at(8, i))
    put(6, at(8, 7))
    put(7, at(8, 8))
    put(8, at(7, 8))
    for (let i = 9; i < 15; i++) put(i, at(14 - i, 8))
  } else {
    for (let i = 0; i < 8; i++) put(i, at(size - 1 - i, 8))
    for (let i = 8; i < 15; i++) put(i, at(8, size - 15 + i))
  }
  return bits
}

function checkFormat(q) {
  const b1 = readFormatInfo(q, 1)
  const b2 = readFormatInfo(q, 2)
  assert.strictEqual(b1, b2, '格式信息两份必须一致')
  const v = b1 ^ 0x5412
  const data = v >> 10
  let rem = data
  for (let i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537)
  assert.strictEqual(rem & 0x3ff, v & 0x3ff, '格式信息 BCH(15,5) 校验失败')
  assert.strictEqual(data >> 3, ECC_BITS[q.ecc], '纠错等级指示位')
  assert.strictEqual(data & 7, q.mask, 'mask 编号')
  // 固定暗模块：第 8 列、第 size-8 行
  assert.strictEqual(q.modules[q.size - 8][8], 1, '固定暗模块 (8, size-8) 应为暗')
}

function checkVersionInfo(q) {
  if (q.version < 7) return
  const size = q.size
  let bits = 0
  for (let i = 0; i < 18; i++) {
    const a = size - 11 + (i % 3)
    const b = Math.floor(i / 3)
    const v = q.modules[b][a]
    assert.strictEqual(q.modules[a][b], v, '版本信息两份必须一致')
    bits |= v << i
  }
  let rem = bits >> 12
  for (let i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1f25)
  assert.strictEqual(rem & 0xfff, bits & 0xfff, '版本信息 BCH(18,6) 校验失败')
  assert.strictEqual(bits >> 12, q.version, '版本信息版本号')
}

function checkFunctionPatterns(q) {
  const size = q.size
  const m = q.modules
  const isDark = (x, y) => m[y][x] === 1
  // 探测图形 + 分隔符
  const checkFinder = (cx, cy) => {
    for (let dy = -3; dy <= 3; dy++) {
      for (let dx = -3; dx <= 3; dx++) {
        const dist = Math.max(Math.abs(dx), Math.abs(dy))
        assert.strictEqual(isDark(cx + dx, cy + dy), dist !== 2, `探测图形 (${cx + dx},${cy + dy})`)
      }
    }
  }
  checkFinder(3, 3)
  checkFinder(size - 4, 3)
  checkFinder(3, size - 4)
  for (let i = 0; i <= 7; i++) {
    assert.strictEqual(isDark(7, i), false, '左上分隔符（列 7）')
    assert.strictEqual(isDark(i, 7), false, '左上分隔符（行 7）')
    assert.strictEqual(isDark(size - 8, i), false, '右上分隔符')
    assert.strictEqual(isDark(i, size - 8), false, '左下分隔符')
  }
  // 时序图形
  for (let i = 8; i < size - 8; i++) {
    assert.strictEqual(isDark(i, 6), i % 2 === 0, `时序（行 6，列 ${i}）`)
    assert.strictEqual(isDark(6, i), i % 2 === 0, `时序（列 6，行 ${i}）`)
  }
  // 校正图形
  const pos = ALIGN[q.version]
  for (let i = 0; i < pos.length; i++) {
    for (let j = 0; j < pos.length; j++) {
      if ((i === 0 && j === 0) || (i === 0 && j === pos.length - 1) || (i === pos.length - 1 && j === 0)) continue
      for (let dy = -2; dy <= 2; dy++) {
        for (let dx = -2; dx <= 2; dx++) {
          assert.strictEqual(isDark(pos[i] + dx, pos[j] + dy), Math.max(Math.abs(dx), Math.abs(dy)) !== 1, `校正图形 (${pos[i] + dx},${pos[j] + dy})`)
        }
      }
    }
  }
  // 功能模块图与独立重建的一致
  const expected = expectedFunctionMap(q.version)
  let count = 0
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      assert.strictEqual(q.isFunction[y][x], expected[y][x], `功能模块图 (${x},${y})`)
      if (expected[y][x]) count++
    }
  }
  const dataModules = size * size - count
  // 可用数据比特 = 总码字 × 8 + 剩余比特（v1:0, v2~6:7, v7+:3）
  // 剩余比特（填充位）：v1 为 0，v2~v6 为 7，v7~v10 为 0（由功能模块数反推：size² − 功能模块 − 码字×8）
  const remainder = remainderBitsOf(q.version)
  assert.strictEqual(dataModules, enc.TOTAL_CODEWORDS[q.version] * 8 + remainder, '数据模块数')
}

function decodePayload(q) {
  const un = unmask(q)
  const read = readCodewords(un)
  assert.strictEqual(read.codewords.length, enc.TOTAL_CODEWORDS[q.version], '总码字数')
  assert.strictEqual(read.remainderBits, remainderBitsOf(q.version), '剩余比特数')
  const parts = deInterleave(read.codewords, q.version, q.ecc)
  parts.forEach((p) => {
    syndromes(p).forEach((s, j) => assert.strictEqual(s, 0, `RS 校验子 S${j} 应为 0`))
  })
  // 拼回数据码字流并解析 Byte 模式
  const data = []
  parts.forEach((p) => Array.prototype.push.apply(data, p.data))
  const bits = []
  data.forEach((byte) => {
    for (let i = 7; i >= 0; i--) bits.push((byte >>> i) & 1)
  })
  let p = 0
  const take = (n) => {
    let v = 0
    for (let i = 0; i < n; i++) v = (v << 1) | bits[p++]
    return v
  }
  assert.strictEqual(take(4), 4, '模式指示应为 Byte(0100)')
  const len = take(q.version <= 9 ? 8 : 16)
  const bytes = []
  for (let i = 0; i < len; i++) bytes.push(take(8))
  return Buffer.from(bytes)
}

function checkAll(text, opts) {
  const q = enc.encode(text, opts)
  assert.strictEqual(q.modules.length, q.size, '矩阵行数')
  q.modules.forEach((row) => assert.strictEqual(row.length, q.size, '矩阵列数'))
  assert.ok(q.mask >= 0 && q.mask < 8, 'mask 范围')
  checkFunctionPatterns(q)
  checkFormat(q)
  checkVersionInfo(q)
  assert.deepStrictEqual(decodePayload(q), Buffer.from(text, 'utf8'), '解码结果应与输入一致')
  return q
}

// ---------- 用例 ----------
// (1) 动态码内容：v2 或 v3（M 等级）
const sample = 'YQ2600001234|K7M2-9XQA-3BFD'
const q1 = enc.encode(sample, { ecc: 'M' })
assert.ok(q1.size === 25 || q1.size === 29, `size 应为 25 或 29，实际 ${q1.size}`)
assert.strictEqual(q1.size, 21 + 4 * (q1.version - 1))
checkAll(sample, { ecc: 'M' })
checkAll(sample, { ecc: 'L' })
checkAll(sample) // 默认 M

// (6) 同一输入两次编码完全一致
const again = enc.encode(sample, { ecc: 'M' })
assert.deepStrictEqual(again, q1, '同一输入两次编码结果应一致')

// 容量边界：v1-M 14 字节 → v1；15 字节 → v2
assert.strictEqual(enc.byteCapacity(1, 'M'), 14)
assert.strictEqual(enc.byteCapacity(2, 'M'), 26)
assert.strictEqual(enc.byteCapacity(10, 'M'), 213)
assert.strictEqual(enc.encode('a'.repeat(14), { ecc: 'M' }).version, 1)
assert.strictEqual(enc.encode('a'.repeat(15), { ecc: 'M' }).version, 2)
assert.strictEqual(enc.encode('a'.repeat(271), { ecc: 'L' }).version, 10) // v10-L 容量 271
assert.strictEqual(enc.byteCapacity(10, 'L'), 271)

// 各版本、各等级都走一遍结构检查（v1~v10 × L/M/Q/H）
let total = 0
for (let v = 1; v <= 10; v++) {
  ;['L', 'M', 'Q', 'H'].forEach((ecc) => {
    const cap = enc.byteCapacity(v, ecc)
    // 总码字数一致性
    const blocks = enc.DATA_BLOCKS[ecc][v]
    let blockCount = 0
    blocks.forEach((b) => {
      blockCount += b[0]
    })
    assert.strictEqual(enc.dataCodewordCount(v, ecc) + enc.eccCodewordCount(v, ecc) * blockCount, enc.TOTAL_CODEWORDS[v], `v${v}-${ecc} 码字总数`)
    const text = 'x'.repeat(Math.max(1, cap - 6)) + '中文' // 满载（'中文' 占 6 字节）+ 多字节
    checkAll(text, { ecc })
    total++
  })
}
// 逐版本满载 + 中文 + emoji（UTF-8 4 字节）
checkAll('阳泉文旅卡·娘子关', { ecc: 'M' })
checkAll('https://card.example.com/gh/?invite=YQGH001', { ecc: 'H' })
checkAll('emoji 😀 ok', { ecc: 'Q' })
assert.deepStrictEqual(Buffer.from(enc.utf8Encode('中文😀é')), Buffer.from('中文😀é', 'utf8'), 'UTF-8 编码')

// (7) 超长输入抛错；非法等级抛错
assert.throws(() => enc.encode('a'.repeat(214), { ecc: 'M' }), /too long/)
assert.throws(() => enc.encode('a'.repeat(272), { ecc: 'L' }), /too long/)
assert.throws(() => enc.encode('abc', { ecc: 'Z' }), /unsupported/)

console.log(`qrcode tests passed (${total} version/ecc combinations + boundaries)`)
