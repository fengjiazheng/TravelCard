<script setup lang="ts">
// 后台布局：左侧菜单（开发文档 4.4 的 12 个页面）+ 顶栏。菜单项的权限过滤见 router 里的 canAccess。
import { useRoute, useRouter } from 'vue-router'
import { computed } from 'vue'
import { canAccess } from '../router'

const route = useRoute()
const router = useRouter()

interface MenuItem {
  key: string
  title: string
  roles?: string[]
}

const MENUS: MenuItem[] = [
  { key: 'dashboard', title: '工作台' },
  { key: 'products', title: '卡产品与价格', roles: ['OPERATOR'] },
  { key: 'orders', title: '订单管理' },
  { key: 'cards', title: '卡管理', roles: ['OPERATOR'] },
  { key: 'holder-verify', title: '实名审核', roles: ['OPERATOR'] },
  { key: 'merchants', title: '商户与权益', roles: ['OPERATOR'] },
  { key: 'verify-accounts', title: '核销员管理', roles: ['OPERATOR'] },
  { key: 'verify-records', title: '核销记录' },
  { key: 'settle', title: '结算管理' },
  { key: 'channels', title: '工会管理', roles: ['OPERATOR'] },
  { key: 'params', title: '参数与审计' },
  { key: 'users', title: '账号权限', roles: ['SUPER_ADMIN'] },
]

const roleCode = computed(() => localStorage.getItem('yq.admin.roleCode'))
const visibleMenus = computed(() => MENUS.filter((m) => canAccess(m.roles, roleCode.value)))
const activeKey = computed(() => (route.meta.key as string) ?? 'dashboard')
const adminName = computed(() => localStorage.getItem('yq.admin.name'))
const roleNames: Record<string, string> = { SUPER_ADMIN: '超级管理员', OPERATOR: '运营专员', FINANCE: '财务' }

function logout() {
  localStorage.removeItem('yq.admin.token')
  localStorage.removeItem('yq.admin.roleCode')
  localStorage.removeItem('yq.admin.name')
  router.push('/login')
}
</script>

<template>
  <el-container class="layout">
    <el-aside width="200px" class="aside">
      <div class="brand">阳泉文旅卡 · 后台</div>
      <el-menu :default-active="activeKey" router background-color="#0d47a1" text-color="#cfe2f9" active-text-color="#ffffff">
        <el-menu-item v-for="m in visibleMenus" :key="m.key" :index="'/' + m.key">{{ m.title }}</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="title">{{ route.meta.title }}</span>
        <span class="spacer" />
        <span class="muted">{{ adminName }} · {{ roleNames[roleCode ?? ''] ?? roleCode }}</span>
        <el-button link type="primary" @click="logout">退出</el-button>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100vh;
}
.aside {
  background: #0d47a1;
  color: #fff;
}
.brand {
  height: 56px;
  line-height: 56px;
  padding: 0 18px;
  font-weight: 800;
  font-size: 15px;
  color: #fff;
  border-bottom: 1px solid rgba(255, 255, 255, 0.12);
}
.aside :deep(.el-menu) {
  border-right: none;
}
.aside :deep(.el-menu-item.is-active) {
  background: #1565c0;
}
.header {
  display: flex;
  align-items: center;
  gap: 12px;
  border-bottom: 1px solid #e4eaf0;
  background: #fff;
}
.title {
  font-weight: 800;
  color: #0d47a1;
}
.spacer {
  flex: 1;
}
.main {
  background: #f5f7fa;
}
</style>
