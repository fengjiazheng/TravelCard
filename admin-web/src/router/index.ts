import { createRouter, createWebHistory } from 'vue-router'
import AdminLayout from '../layouts/AdminLayout.vue'

/**
 * 路由与开发文档 4.4 的后台页面编号一一对应（B1~B12）。
 * meta.key 用于侧边栏高亮；meta.roles 为空表示所有后台角色可进，具体接口级权限由后端注解校验。
 * 页面组件在 ../views/<name>.vue，由各 Worker 填充实现。
 */
export const TOKEN_KEY = 'yq.admin.token'

export const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { title: '登录', public: true } },
    {
      path: '/',
      component: AdminLayout,
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', name: 'dashboard', component: () => import('../views/DashboardView.vue'), meta: { title: '工作台', key: 'dashboard', pageId: 'B1' } },
        { path: 'products', name: 'products', component: () => import('../views/ProductsView.vue'), meta: { title: '卡产品与价格规则', key: 'products', pageId: 'B2', roles: ['OPERATOR'] } },
        { path: 'orders', name: 'orders', component: () => import('../views/OrdersView.vue'), meta: { title: '订单管理', key: 'orders', pageId: 'B3' } },
        { path: 'cards', name: 'cards', component: () => import('../views/CardsView.vue'), meta: { title: '卡管理', key: 'cards', pageId: 'B4', roles: ['OPERATOR'] } },
        { path: 'holders/verify', name: 'holder-verify', component: () => import('../views/HolderVerifyView.vue'), meta: { title: '实名审核', key: 'holder-verify', pageId: 'B5', roles: ['OPERATOR'] } },
        { path: 'merchants', name: 'merchants', component: () => import('../views/MerchantsView.vue'), meta: { title: '商户与权益', key: 'merchants', pageId: 'B6', roles: ['OPERATOR'] } },
        { path: 'verify-accounts', name: 'verify-accounts', component: () => import('../views/VerifyAccountsView.vue'), meta: { title: '核销员管理', key: 'verify-accounts', pageId: 'B7', roles: ['OPERATOR'] } },
        { path: 'verify-records', name: 'verify-records', component: () => import('../views/VerifyRecordsView.vue'), meta: { title: '核销记录', key: 'verify-records', pageId: 'B8' } },
        { path: 'settle', name: 'settle', component: () => import('../views/SettleView.vue'), meta: { title: '结算管理', key: 'settle', pageId: 'B9' } },
        { path: 'channels', name: 'channels', component: () => import('../views/ChannelsView.vue'), meta: { title: '工会管理', key: 'channels', pageId: 'B10', roles: ['OPERATOR'] } },
        { path: 'params', name: 'params', component: () => import('../views/ParamsView.vue'), meta: { title: '参数与审计', key: 'params', pageId: 'B11' } },
        { path: 'users', name: 'users', component: () => import('../views/UsersView.vue'), meta: { title: '账号与权限', key: 'users', pageId: 'B12', roles: ['SUPER_ADMIN'] } },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

/** 后台角色：SUPER_ADMIN 恒通过；meta.roles 为空表示都能进。 */
export function canAccess(roles: string[] | undefined, roleCode: string | null): boolean {
  if (!roles || roles.length === 0) return true
  if (roleCode === 'SUPER_ADMIN') return true
  return !!roleCode && roles.includes(roleCode)
}

// 路由守卫：未登录跳登录页；无权限的菜单跳工作台
router.beforeEach((to) => {
  const token = localStorage.getItem(TOKEN_KEY)
  const roleCode = localStorage.getItem('yq.admin.roleCode')
  if (!to.meta.public && !token) return { path: '/login', query: { redirect: to.fullPath } }
  if (to.meta.public && token) return '/'
  if (!canAccess(to.meta.roles as string[] | undefined, roleCode)) return '/dashboard'
  return true
})
