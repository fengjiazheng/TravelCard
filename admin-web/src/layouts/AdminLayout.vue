<script setup lang="ts">
// 后台布局：石青侧栏（品牌 + 菜单）+ 顶栏（页面标题 + 账号）+ 内容区。菜单按角色过滤见 router 的 canAccess。
import { useRoute, useRouter } from 'vue-router'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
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
const adminAccount = computed(() => localStorage.getItem('yq.admin.account'))
const roleNames: Record<string, string> = { SUPER_ADMIN: '超级管理员', OPERATOR: '运营专员', FINANCE: '财务' }
const roleLabel = computed(() => roleNames[roleCode.value ?? ''] ?? roleCode.value ?? '')
/** 顶栏显示的账号：没有账号时用姓名；姓名和角色名相同（如「超级管理员」）时不再重复 */
const displayName = computed(() => {
  const n = adminAccount.value || adminName.value || ''
  return n && n !== roleLabel.value ? n : ''
})

// 窄于 900px 时侧栏收起，顶栏出现菜单按钮
const isNarrow = ref(false)
const menuOpen = ref(false)
let mq: MediaQueryList | null = null

function onMedia(e: MediaQueryList | MediaQueryListEvent): void {
  isNarrow.value = e.matches
  if (!e.matches) menuOpen.value = false
}

onMounted(() => {
  mq = window.matchMedia('(max-width: 899px)')
  onMedia(mq)
  mq.addEventListener('change', onMedia)
})

onBeforeUnmount(() => {
  mq?.removeEventListener('change', onMedia)
})

watch(
  () => route.fullPath,
  () => {
    menuOpen.value = false
  },
)

function logout() {
  localStorage.removeItem('yq.admin.token')
  localStorage.removeItem('yq.admin.roleCode')
  localStorage.removeItem('yq.admin.name')
  localStorage.removeItem('yq.admin.account')
  router.push('/login')
}
</script>

<template>
  <div class="layout" :class="{ 'is-narrow': isNarrow, 'menu-open': menuOpen }" @keydown.esc="menuOpen = false">
    <!-- 窄屏收起时侧栏在屏幕外：用 inert 让键盘焦点和读屏都跳过它，否则 Tab 会落到看不见的菜单项上 -->
    <aside class="aside on-ink" :inert="isNarrow && !menuOpen" :aria-hidden="isNarrow && !menuOpen">
      <div class="brand">
        <span class="gate" aria-hidden="true" />
        <span class="brand-name">阳泉文旅卡</span>
      </div>
      <nav class="menu" aria-label="后台菜单">
        <router-link v-for="m in visibleMenus" :key="m.key" :to="'/' + m.key" class="menu-item" :class="{ 'is-active': activeKey === m.key }">
          {{ m.title }}
        </router-link>
      </nav>
    </aside>
    <div v-if="isNarrow && menuOpen" class="menu-mask" @click="menuOpen = false" />
    <div class="body">
      <header class="topbar">
        <button v-if="isNarrow" type="button" class="menu-toggle" aria-label="打开菜单" :aria-expanded="menuOpen" @click="menuOpen = !menuOpen">
          <svg width="20" height="20" viewBox="0 0 20 20" aria-hidden="true"><path d="M3 5h14M3 10h14M3 15h14" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" /></svg>
        </button>
        <h1 class="page-title">{{ route.meta.title }}</h1>
        <div class="account">
          <span v-if="displayName" class="account-name">{{ displayName }}</span>
          <span class="account-role">{{ roleLabel }}</span>
          <button type="button" class="logout" @click="logout">退出</button>
        </div>
      </header>
      <main class="main">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  min-height: 100vh;
}

/* ---------- 侧栏 ---------- */
.aside {
  position: sticky;
  top: 0;
  flex: none;
  width: var(--aside-width);
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--yq-ink);
  color: var(--yq-on-ink);
  z-index: 20;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: var(--topbar-height);
  padding: 0 20px;
  flex: none;
}
.gate {
  flex: none;
  width: 16px;
  height: 24px;
  border: 2px solid var(--yq-cinnabar);
  border-bottom: 0;
  border-radius: 8px 8px 0 0;
}
.brand-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--yq-white);
}
.menu {
  display: flex;
  flex-direction: column;
  padding: 8px 0;
  overflow-y: auto;
}
.menu-item {
  position: relative;
  display: flex;
  align-items: center;
  height: 44px;
  padding: 0 20px;
  font-size: 14px;
  color: var(--yq-on-ink);
  text-decoration: none;
}
.menu-item:hover {
  background: var(--yq-ink-2);
  color: var(--yq-white);
}
.menu-item.is-active {
  background: var(--yq-ink-2);
  color: var(--yq-white);
}
.menu-item.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 3px;
  background: var(--yq-white);
}

/* ---------- 主体 ---------- */
.body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.topbar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 16px;
  height: var(--topbar-height);
  padding: 0 24px;
  background: var(--yq-white);
  border-bottom: 1px solid var(--yq-line-2);
}
.page-title {
  margin: 0;
  font-size: var(--fs-title);
  font-weight: 600;
  line-height: 1.3;
  color: var(--yq-text);
}
.account {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
}
.account-name {
  color: var(--yq-text);
}
.account-role {
  color: var(--yq-text-3);
}
.logout {
  height: 32px;
  padding: 0 10px;
  margin-left: 4px;
  border: 1px solid var(--yq-line);
  border-radius: 4px;
  background: var(--yq-white);
  color: var(--yq-text-2);
  font: inherit;
  cursor: pointer;
}
.logout:hover {
  border-color: var(--yq-stone);
  color: var(--yq-ink);
}
.main {
  flex: 1;
  padding: 16px 24px 32px;
}
.menu-toggle {
  display: none;
  width: 36px;
  height: 36px;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--yq-line);
  border-radius: 4px;
  background: var(--yq-white);
  color: var(--yq-text);
  cursor: pointer;
}
.menu-mask {
  display: none;
}

/* ---------- 窄于 900px：侧栏收起，菜单按钮打开 ---------- */
@media (max-width: 899px) {
  .aside {
    position: fixed;
    left: 0;
    top: 0;
    transform: translateX(-100%);
    transition: transform 0.2s ease;
  }
  .layout.menu-open .aside {
    transform: none;
  }
  .menu-toggle {
    display: inline-flex;
  }
  .menu-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 15;
    background: rgba(28, 47, 54, 0.45);
  }
  .topbar,
  .main {
    padding-left: 16px;
    padding-right: 16px;
  }
  .account-name,
  .account-role {
    display: none;
  }
}
</style>
