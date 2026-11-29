import { createRouter, createWebHistory } from 'vue-router'
import { MUST_CHANGE_PWD_KEY, TOKEN_KEY } from '../api/http'
import { isAdmin, isMustChangePwd } from '../utils/session'

/**
 * 路由与开发文档 4.2 的页面编号一一对应（V1~V7）。
 * meta.title 用于导航栏标题；meta.public 为 true 表示不需要登录态；
 * meta.verifyRole 为 2 表示只有景区管理员（localStorage 里的 role=2）可进。
 * 页面组件在 ../views/<name>.vue。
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

// 路由守卫：未登录跳登录页；未改初始密码的账号只能停留在改密页；结算对账只有景区管理员可进
router.beforeEach((to) => {
  const token = localStorage.getItem(TOKEN_KEY)
  const mustChange = localStorage.getItem(MUST_CHANGE_PWD_KEY) === '1'
  if (!to.meta.public && !token) return { path: '/login', query: { redirect: to.fullPath } }
  if (token && mustChange && to.path !== '/change-password') return '/change-password'
  // 已登录（且不需要改密）访问登录页 → 直接进首页或 redirect
  if (token && !mustChange && to.path === '/login') return (to.query.redirect as string) || '/'
  if (to.path === '/change-password' && !token) return { path: '/login', query: { redirect: to.fullPath } }
  const need = to.meta.verifyRole as number | undefined
  if (need && !isAdmin()) return '/'
  return true
})
