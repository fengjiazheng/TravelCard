// 脱敏（文档 4.5.6）：姓名保留姓氏（复姓保留两字），其余以 * 代替；身份证前 4 位 + 10 个 * + 后 4 位；
// 手机号前 3 位 + **** + 后 4 位。纯函数，无 wx 依赖。
// 注意：接口返回的已是脱敏值，页面只做展示；这里的函数用于本地校验预览与单测。

// 常见复姓（判断「保留前两字」）
const COMPOUND_SURNAMES = [
  '欧阳', '太史', '端木', '上官', '司马', '东方', '独孤', '南宫', '万俟', '闻人',
  '夏侯', '诸葛', '尉迟', '公羊', '赫连', '澹台', '皇甫', '宗政', '濮阳', '公冶',
  '太叔', '申屠', '公孙', '慕容', '仲孙', '钟离', '长孙', '宇文', '司徒', '鲜于',
  '司空', '闾丘', '子车', '亓官', '司寇', '巫马', '公西', '颛孙', '壤驷', '公良',
  '漆雕', '乐正', '宰父', '谷梁', '拓跋', '夹谷', '轩辕', '令狐', '段干', '百里',
  '呼延', '东郭', '南门', '羊舌', '微生', '左丘', '东门', '西门', '南荣', '第五',
]

function maskSegment(seg) {
  const n = seg.length
  if (n <= 1) return seg
  const compound = COMPOUND_SURNAMES.some((c) => seg.startsWith(c))
  const keep = compound ? 2 : 1
  if (keep >= n) return seg
  return seg.slice(0, keep) + new Array(n - keep + 1).join('*')
}

/** maskName('张三') → '张*'；'欧阳锋' → '欧阳*'；复姓保留两字；外国人名按空格分段各自处理；空值 → ''。 */
function maskName(name) {
  if (name === null || name === undefined) return ''
  const s = String(name).trim()
  if (!s) return ''
  return s.split(/\s+/).map(maskSegment).join(' ')
}

/** maskIdCard('140321199001011234') → '1403**********1234'；长度不足时只保留首尾各 1 位，中间全 *。 */
function maskIdCard(no) {
  if (no === null || no === undefined) return ''
  const s = String(no).trim()
  if (!s) return ''
  if (s.length === 18) return s.slice(0, 4) + '**********' + s.slice(14)
  if (s.length <= 2) return new Array(s.length + 1).join('*')
  return s.charAt(0) + new Array(s.length - 1).join('*') + s.charAt(s.length - 1)
}

/** maskMobile('13800005678') → '138****5678'。 */
function maskMobile(mobile) {
  if (mobile === null || mobile === undefined) return ''
  const s = String(mobile).trim()
  if (!s) return ''
  if (s.length >= 7) return s.slice(0, 3) + '****' + s.slice(s.length - 4)
  return new Array(s.length + 1).join('*')
}

module.exports = { COMPOUND_SURNAMES, maskName, maskIdCard, maskMobile }
