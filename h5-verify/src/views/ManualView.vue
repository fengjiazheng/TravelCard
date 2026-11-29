<script setup lang="ts">
// V2a 手输卡号（文档 4.2 V2a）：12 位卡号（YQ + 10 位数字），自动转大写去空格 → GET /verify/card/by-no（3 秒超时）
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
    error.value = '卡号有误：应为 YQ 开头的 12 位（YQ + 10 位数字），请核对'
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
    <div class="note" style="margin-top: 0">游客手机无信号、无法出示动态码时使用。手输不校验动态码，查卡后同样进入「核对持卡人 → 确认核销」。</div>

    <form class="card" @submit.prevent="submit">
      <div class="field">
        <label for="card-no">卡号（共 12 位，见持卡人「卡包」）</label>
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
        <div v-if="error" class="err">{{ error }}</div>
      </div>
      <button type="submit" class="btn-primary btn-big" :disabled="busy">{{ busy ? '查询中…' : '查询并核对持卡人' }}</button>
    </form>

    <div class="card">
      <div class="ttl">说明</div>
      <ul class="bullets">
        <li>卡号规则：YQ + 10 位数字，共 12 位；输入时自动转大写、忽略空格</li>
        <li>核销方式记为「手输卡号」，与扫码记录同样计入结算</li>
        <li>卡状态、有效期、当日限次、节假日排除照常校验</li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.bullets {
  margin: 0;
  padding-left: 18px;
  font-size: 14px;
  line-height: 1.7;
  color: #455a64;
}
</style>
