<script setup lang="ts">
// 状态：默认「小圆点 + 文字」；需要人处理的状态用 variant="tag"（浅底标签）。同一个状态全站一个叫法。
import { computed } from 'vue'
import type { TagType } from '../../utils/trade'

const props = withDefaults(
  defineProps<{
    text?: string | number | null
    /** 语义色：success / warning / danger / info / primary */
    type?: TagType
    /** dot（默认）小圆点 + 文字；tag 浅底标签 */
    variant?: 'dot' | 'tag'
    size?: 'small' | 'default' | 'large'
  }>(),
  { text: '', type: 'info', variant: 'dot', size: 'small' },
)

const hasText = computed(() => props.text !== '' && props.text !== null && props.text !== undefined && props.text !== '—')
const label = computed(() => (hasText.value ? String(props.text) : '—'))
</script>

<template>
  <span class="status" :class="[`tone-${type}`, { 'is-tag': variant === 'tag' && hasText }]">
    <span v-if="hasText" class="status-dot" aria-hidden="true" />
    <span>{{ label }}</span>
  </span>
</template>
