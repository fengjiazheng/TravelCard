<script setup lang="ts">
// V4 / V4b 核销结果：成功 2 秒自动回首页并语音播报；失败显示原因 + 下一步（不自动返回，不给检票员看错误码）
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { formatDateTime } from '../utils/format'
import { benefitText, holderText, isNetworkCode, otherCommonCauses, verifyFailGuide } from '../utils/verify-status'
import { speak } from '../utils/voice'
import { loginInfo } from '../utils/session'
import { clearResult, getResult, type VerifyOutcome } from '../store/verify-flow'

const router = useRouter()
const merchantName = loginInfo().merchantName

const AUTO_BACK_MS = 2000
const outcome = ref<VerifyOutcome | null>(null)
const counting = ref(false)
const showOthers = ref(false)
let timer: ReturnType<typeof setTimeout> | null = null

const ok = computed(() => outcome.value?.ok === true)
// 网络异常（-1 / -2）不应该进到本页；万一进了也按「网络异常」展示，不叫「核销失败」
const isNetwork = computed(() => !ok.value && isNetworkCode(failure.value?.code))
const title = computed(() => (ok.value ? '核销成功' : isNetwork.value ? '网络异常' : '核销失败'))
const tone = computed(() => (ok.value ? 'ok' : isNetwork.value ? 'warn' : 'ng'))
const success = computed(() => (outcome.value && outcome.value.ok ? outcome.value : null))
const failure = computed(() => (outcome.value && !outcome.value.ok ? outcome.value : null))
const guide = computed(() => (failure.value ? verifyFailGuide(failure.value.code) : null))
const others = computed(() => otherCommonCauses(failure.value?.code))
/** 接口 msg 比「原因」多出来的细节（如已核销的时间），有才显示 */
const detail = computed(() => {
  const msg = failure.value?.msg?.trim()
  if (!msg || !guide.value || msg === guide.value.text) return ''
  return msg
})
const benefit = computed(() => benefitText(success.value?.pending?.card))
const holder = computed(() => holderText({ holderMask: success.value?.data.holderMask || undefined, holderName: success.value?.data.holderName }))
const cardTail = computed(() => success.value?.data.cardNoTail || success.value?.pending.cardNo.slice(-4) || '')

function goHome(): void {
  stopTimer()
  clearResult()
  router.replace('/')
}

function goRecords(): void {
  stopTimer()
  clearResult()
  router.push('/records')
}

function stopTimer(): void {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  counting.value = false
}

onMounted(() => {
  const r = getResult()
  if (!r) {
    router.replace('/')
    return
  }
  outcome.value = r
  if (r.ok) {
    speak('核销成功')
    counting.value = true
    timer = setTimeout(goHome, AUTO_BACK_MS)
  } else {
    // 失败态由 ConfirmView 已播报；刷新进入时再播一次
    speak('核销失败')
  }
})

onBeforeUnmount(stopTimer)

defineExpose({ goHome })
</script>

<template>
  <div class="page result">
    <template v-if="outcome && outcome.ok && success">
      <svg class="result-icon ok" viewBox="0 0 96 96" aria-hidden="true">
        <path d="M20 52l20 20 36-44" fill="none" stroke="currentColor" stroke-width="10" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      <h1 class="result-title ok">核销成功</h1>
      <p class="hint center result-hint">{{ counting ? '2 秒后回到扫码' : '' }}</p>

      <div class="card result-card">
        <div class="row"><span class="k">时间</span><span class="v num">{{ formatDateTime(success.data.verifyTime) || '—' }}</span></div>
        <div class="row">
          <span class="k">持卡人</span>
          <span class="v">{{ holder || '—' }} <span class="num rec-card">…{{ cardTail }}</span></span>
        </div>
        <div class="row"><span class="k">景区</span><span class="v">{{ success.data.merchantName || merchantName || '—' }}</span></div>
        <div class="row"><span class="k">权益</span><span class="v">{{ benefit || '—' }}</span></div>
      </div>

      <button type="button" class="btn-primary" @click="goHome">继续扫码</button>
    </template>

    <template v-else-if="failure">
      <svg v-if="isNetwork" class="result-icon warn" viewBox="0 0 96 96" aria-hidden="true">
        <path d="M48 22v34" fill="none" stroke="currentColor" stroke-width="10" stroke-linecap="round" />
        <circle cx="48" cy="72" r="6" fill="currentColor" />
      </svg>
      <svg v-else class="result-icon ng" viewBox="0 0 96 96" aria-hidden="true">
        <path d="M26 26l44 44M70 26L26 70" fill="none" stroke="currentColor" stroke-width="10" stroke-linecap="round" />
      </svg>
      <h1 class="result-title" :class="tone">{{ title }}</h1>
      <p class="fail-reason" role="alert">{{ guide?.text }}</p>
      <p class="fail-next">{{ guide?.guide }}</p>
      <p v-if="detail" class="hint center result-hint">{{ detail }}</p>

      <div class="card others">
        <button type="button" class="toggle" :class="{ open: showOthers }" :aria-expanded="showOthers" @click="showOthers = !showOthers">
          其他常见原因
          <svg viewBox="0 0 20 20" aria-hidden="true">
            <path d="M5 8l5 5 5-5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </button>
        <ul v-if="showOthers" class="causes">
          <li v-for="o in others" :key="o.code"><span class="c">{{ o.cause }}</span><span class="t">{{ o.text }}</span></li>
        </ul>
      </div>

      <div class="dock">
        <button type="button" class="btn-primary" @click="goHome">重新扫码</button>
        <button type="button" class="btn-ghost" @click="goRecords">查看当日记录</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.result-hint {
  margin: 0 0 4px;
}
.result-card {
  margin-top: 16px;
}
.rec-card {
  font-weight: 400;
  color: var(--yq-text-2);
}
.others {
  margin-top: 16px;
}
</style>
