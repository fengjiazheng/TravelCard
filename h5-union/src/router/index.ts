import { createRouter, createWebHistory } from 'vue-router'
import { TOKEN_KEY } from '../api/http'

/** 邀请码的 localStorage key（入口链接 /gh/{inviteCode} → 登录页写入） */
export const INVITE_KEY = 'yq.channel.inviteCode'

export { TOKEN_KEY }

/**
 * 路由与开发文档 4.3 的页面编号一一对应（G0~G5）。
 * 入口链接形如 https://card.xxx.com/gh/{inviteCode}（部署 base 为 /gh/），
 * 所以 /:inviteCode 就是登录页，登录页从路径参数里读取邀请码并存入 localStorage['yq.channel.inviteCode']。
 * 页面组件在 ../views/<name>.vue。
 */
export const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { title: '工会团购', public: true, pageId: 'G0' } },
    { path: '/:inviteCode', name: 'login-invite', component: () => import('../views/LoginView.vue'), meta: { title: '工会团购', public: true, pageId: 'G0' } },
    { path: '/', name: 'orders', component: () => import('../views/OrderListView.vue'), meta: { title: '我的团购单', pageId: 'G0a' } },
    { path: '/orders/new', name: 'order-new', component: () => import('../views/OrderNewView.vue'), meta: { title: '团购下单', pageId: 'G1' } },
    { path: '/orders/:id/contract', name: 'contract', component: () => import('../views/ContractInvoiceView.vue'), meta: { title: '合同与发票', pageId: 'G2' } },
    { path: '/orders/:id/import', name: 'import', component: () => import('../views/ImportView.vue'), meta: { title: '名单导入', pageId: 'G3' } },
    { path: '/orders/:id/codes', name: 'codes', component: () => import('../views/CodesView.vue'), meta: { title: '兑换码', pageId: 'G4' } },
    { path: '/orders/:id/progress', name: 'progress', component: () => import('../views/ProgressView.vue'), meta: { title: '进度与对账', pageId: 'G5' } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 路由守卫：未登录跳回登录页（优先带邀请码的入口链接）；已登录访问登录页直接进列表
router.beforeEach((to) => {
  const token = localStorage.getItem(TOKEN_KEY)
  const invite = localStorage.getItem(INVITE_KEY)
  if (!to.meta.public && !token) {
    return { path: invite ? '/' + invite : '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.public && token) return '/'
  return true
})
