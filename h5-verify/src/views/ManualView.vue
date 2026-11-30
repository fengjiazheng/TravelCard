<script setup lang="ts">
// V2a 手输卡号：12 位卡号（YQ + 10 位数字），自动转大写去空格 → GET /verify/card/by-no（3 秒超时）
import { computed, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
import { isValidCardNo, normalizeCardNo } from '../utils/qr'
import { useCardLookup } from '../composables/useCardLookup'

const { busy, lookup } = useCardLookup()

const cardNo = ref('')
const error = ref('')

const normalized = computed(() => normalizeCardNo(cardNo.value))

/** 输入即规范：去空格、转大写 */
function onInput(): void {
  if (cardNo.value !== normalized.value) cardNo.value = normalized.value
  if (error.value) error.value = ''
}

async function submit(): Promise<void> {
  if (busy.value) return
  error.value = ''
  const value = normalized.value
  if (!isValidCardNo(value)) {
    error.value = '卡号有误，应为 YQ 开头的 12 位，请核对'
    return
  }
  const result = await lookup('manual', value)
  // 3001 卡不存在：留在本页提示；其它情况（网络 / 失败页 / 改密页）由 useCardLookup 处理
  if (!result.ok && result.reason === 'stay') error.value = result.msg || '卡号有误，请核对'
  else if (!result.ok && result.reason === 'busy') error.value = result.msg
}
</script>

<template>
  <div class="page">
    <PageHeader title="手输卡号" />
    <p class="lead">游客拿不出动态码时，输入卡包里的卡号</p>

    <form class="card manual-card" @submit.prevent="submit">
      <div class="field">
        <label for="card-no">卡号</label>
        <input
          id="card-no"
          v-model="cardNo"
          class="mono"
          inputmode="text"
          autocomplete="off"
          autocapitalize="characters"
          spellcheck="false"
          placeholder="YQ + 10 位数字"
          maxlength="14"
          @input="onInput"
        />
        <div v-if="error" class="err" role="alert">{{ error }}</div>
      </div>
      <button type="submit" class="btn-primary btn-big" :disabled="busy">{{ busy ? '查询中' : '查询并核对持卡人' }}</button>
    </form>
  </div>
</template>

<style scoped>
.manual-card {
  padding: 20px 16px 16px;
}
</style>
