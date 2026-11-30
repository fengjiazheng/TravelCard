<script setup lang="ts">
// 统一页头：Vant NavBar（随页面滚动，石青底），返回按钮走路由 back；brand 只在登录页用（朱砂券门小标）
import { useRouter } from 'vue-router'

withDefaults(defineProps<{ title: string; back?: boolean; rightText?: string; brand?: boolean }>(), { back: true, rightText: '', brand: false })
const emit = defineEmits<{ (e: 'right'): void }>()
const router = useRouter()

function goBack() {
  if (window.history.length > 1) router.back()
  else router.replace('/')
}
</script>

<template>
  <van-nav-bar
    :title="title"
    :left-arrow="back"
    :right-text="rightText || undefined"
    safe-area-inset-top
    class="page-header"
    @click-left="goBack"
    @click-right="emit('right')"
  >
    <template v-if="brand" #title>
      <span class="brand"><i class="brand-gate" aria-hidden="true"></i>{{ title }}</span>
    </template>
  </van-nav-bar>
</template>

<style>
.page-header {
  margin: 0 calc(-1 * var(--gutter)) 12px;
}
.page-header .van-nav-bar__title {
  font-weight: 600;
}
.page-header .van-nav-bar__arrow,
.page-header .van-nav-bar .van-icon {
  color: var(--yq-white);
}
/* 品牌标：券门（整套工会端唯一的朱砂） */
.brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.brand-gate {
  display: inline-block;
  width: 14px;
  height: 22px;
  border-radius: 7px 7px 0 0;
  background: var(--yq-cinnabar);
}
</style>
