<script setup lang="ts">
// 统一页头：Vant NavBar（随页面滚动，不用 fixed / placeholder，避免多余的定时器与占位），返回按钮走路由 back
import { useRouter } from 'vue-router'

withDefaults(defineProps<{ title: string; back?: boolean; rightText?: string }>(), { back: true, rightText: '' })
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
  />
</template>

<style>
.page-header {
  margin: 0 -12px 10px;
  background: var(--yq-blue);
}
.page-header .van-nav-bar__title {
  font-size: 17px;
  font-weight: 800;
  color: #fff;
}
.page-header .van-nav-bar__text {
  color: #fff;
}
.page-header .van-nav-bar__arrow {
  color: #fff;
  font-size: 20px;
}
.page-header .van-icon {
  color: #fff;
}
</style>
