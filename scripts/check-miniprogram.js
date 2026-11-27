// 校验小程序骨架：app.json 里注册的每个页面都有 js/json/wxml/wxss 四个文件，且 JSON 可解析。
// 用法：node scripts/check-miniprogram.js
const fs = require('fs')
const path = require('path')

const root = path.join(__dirname, '..', 'miniprogram')
const app = JSON.parse(fs.readFileSync(path.join(root, 'app.json'), 'utf8'))
let errors = 0
for (const p of app.pages) {
  for (const ext of ['js', 'json', 'wxml', 'wxss']) {
    const f = path.join(root, `${p}.${ext}`)
    if (!fs.existsSync(f)) {
      console.error(`缺少文件: miniprogram/${p}.${ext}`)
      errors++
    } else if (ext === 'json') {
      try {
        JSON.parse(fs.readFileSync(f, 'utf8'))
      } catch (e) {
        console.error(`JSON 解析失败: miniprogram/${p}.json (${e.message})`)
        errors++
      }
    }
  }
}
for (const t of app.tabBar.list) {
  if (!app.pages.includes(t.pagePath)) {
    console.error(`tabBar 指向未注册页面: ${t.pagePath}`)
    errors++
  }
}
for (const f of ['project.config.json', 'sitemap.json', 'app.js', 'app.wxss']) {
  if (!fs.existsSync(path.join(root, f))) {
    console.error(`缺少文件: miniprogram/${f}`)
    errors++
  }
}
if (errors) {
  console.error(`miniprogram check failed: ${errors} error(s)`)
  process.exit(1)
}
console.log(`miniprogram check ok: ${app.pages.length} pages, ${app.tabBar.list.length} tabs`)
