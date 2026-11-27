import { createRouter, createWebHistory } from 'vue-router'

/**
 * 路由与开发文档 4.2 的页面编号一一对应（V1~V7）。
 * meta.title 用于导航栏标题；meta.public 为 true 表示不需要登录态。
 * 页面组件在 ../views/<name>.vue，由各 Worker 填充实现。
 */
export const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { title: '景区核销端', public: true, pageId: 'V1' } },
    { path: '/change-password', name: 'change-password', component: () => import('../views/ChangePasswordView.vue'), meta: { title: '修改初始密码', public: true, pageId: 'V1a' } },
    { path: '/', name: 'home', component: () => import('../views/HomeView.vue'), meta: { title: '扫码核销', pageId: 'V2' } },
    { path: '/manual', name: 'manual', component: () => import('../views/ManualView.vue'), meta: { title: '手输卡号', pageId: 'V2a' } },
    { path: '/confirm', name: 'confirm', component: () => import('../views/ConfirmView.vue'), meta: { title: '核对持卡人', pageId: 'V3' } },
    { path: '/result', name: 'result', component: () => import('../views/ResultView.vue'), meta: { title: '核销结果', pageId: 'V4' } },
    { path: '/records', name: 'records', component: () => import('../views/RecordsView.vue'), meta: { title: '当日记录', pageId: 'V5' } },
    { path: '/stats', name: 'stats', component: () => import('../views/StatsView.vue'), meta: { title: '统计与异常', pageId: 'V6' } },
    { path: '/settle', name: 'settle', component: () => import('../views/SettleListView.vue'), meta: { title: '结算对账', pageId: 'V7', verifyRole: 2 } },
    { path: '/settle/:id', name: 'settle-detail', component: () => import('../views/SettleDetailView.vue'), meta: { title: '结算单明细', pageId: 'V7', verifyRole: 2 } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 路由守卫：未登录跳登录页；未改初始密码的账号只能停留在改密页
router.beforeEach((to) => {
  const token = localStorage.getItem('yq.verify.token')
  const mustChange = localStorage.getItem('yq.verify.mustChangePwd') === '1'
  if (!to.meta.public && !token) return { path: '/login', query: { redirect: to.fullPath } }
  if (token && mustChange && to.path !== '/change-password') return '/change-password'
  return true
})
