import { createApp } from 'vue'
import Vant from 'vant'
import 'vant/lib/index.css'
import App from './App.vue'
import { router } from './router'
import { setUnauthorizedHandler } from './api/http'
import { clearChannelSession } from './utils/session'
import './styles/index.css'

// 2001：清掉登录态（保留邀请码）并回登录页，带 redirect；登录页本身不跳，避免死循环
setUnauthorizedHandler(() => {
  clearChannelSession()
  const current = router.currentRoute.value
  if (!current.meta.public) {
    router.replace({ path: '/login', query: { redirect: current.fullPath } })
  }
})

createApp(App).use(router).use(Vant).mount('#app')
