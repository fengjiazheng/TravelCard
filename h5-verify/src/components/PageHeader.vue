<script setup lang="ts">
// 统一页头：Vant NavBar（随页面滚动，不用 fixed / placeholder，避免多余的定时器与占位），返回按钮走路由 back。
// 石青底；leftTitle 时标题靠左（首页：左边景区名，右边 #right 放时间，#sub 放检票员姓名 + 角色）。
import { useRouter } from 'vue-router'

withDefaults(defineProps<{ title: string; back?: boolean; rightText?: string; leftTitle?: boolean }>(), { back: true, rightText: '', leftTitle: false })
const emit = defineEmits<{ (e: 'right'): void }>()
const router = useRouter()

function goBack() {
  if (window.history.length > 1) router.back()
  else router.replace('/')
}
</script>

<template>
  <header class="page-header on-ink" :class="{ 'is-left': leftTitle }">
    <van-nav-bar
      :title="title"
      :left-arrow="back"
      :right-text="rightText || undefined"
      safe-area-inset-top
      @click-left="goBack"
      @click-right="emit('right')"
    >
      <template v-if="$slots.right" #right>
        <slot name="right" />
      </template>
    </van-nav-bar>
    <div v-if="$slots.sub" class="page-sub">
      <slot name="sub" />
    </div>
  </header>
</template>
