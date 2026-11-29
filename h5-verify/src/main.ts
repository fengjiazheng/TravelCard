import { createApp } from 'vue'
import Vant from 'vant'
import 'vant/lib/index.css'
import App from './App.vue'
import { router } from './router'
import { setUnauthorizedHandler } from './api/http'
import { clearSession } from './utils/session'
import './styles/index.css'

// 2001：清掉登录态（含流程缓存）并回登录页；路由守卫会自动带 redirect
setUnauthorizedHandler(() => {
  clearSession()
  const current = router.currentRoute.value
  if (current.path !== '/login') {
    router.push({ path: '/login', query: { redirect: current.fullPath } })
  }
})

createApp(App).use(router).use(Vant).mount('#app')
