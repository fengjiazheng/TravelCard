<script setup lang="ts">
// 姓氏头像 + 脱敏姓名（V3 / V5 列表用）
import { computed } from 'vue'
import { surnameOf } from '../utils/verify-status'

const props = withDefaults(defineProps<{ name?: string | null; size?: 'sm' | 'lg' }>(), { name: '', size: 'sm' })
const initial = computed(() => surnameOf(props.name) || '?')
</script>

<template>
  <div class="avatar" :class="size">{{ initial }}</div>
</template>
