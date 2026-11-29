<script setup lang="ts">
// V4 / V4b 核销结果（文档 4.2）：成功 2 秒自动回首页并语音播报；失败显示原因 + 错误码 + 下一步，不自动返回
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
let timer: ReturnType<typeof setTimeout> | null = null

const ok = computed(() => outcome.value?.ok === true)
// 网络异常（-1 / -2）不应该进到本页；万一进了也按「网络异常」展示，不叫「核销失败」
const isNetwork = computed(() => !ok.value && isNetworkCode(failure.value?.code))
const title = computed(() => (ok.value ? '核销成功' : isNetwork.value ? '网络异常' : '核销失败'))
const success = computed(() => (outcome.value && outcome.value.ok ? outcome.value : null))
const failure = computed(() => (outcome.value && !outcome.value.ok ? outcome.value : null))
const guide = computed(() => (failure.value ? verifyFailGuide(failure.value.code) : null))
const others = computed(() => otherCommonCauses(failure.value?.code))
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
      <div class="result-icon ok">✓</div>
      <div class="result-title ok">{{ title }}</div>
      <div class="muted center">语音播报「核销成功」· {{ counting ? '2 秒后自动回到首页' : '' }}</div>
      <div class="card" style="margin-top: 16px">
        <div class="row"><span class="k">核销时间</span><span class="v">{{ formatDateTime(success.data.verifyTime) || '—' }}</span></div>
        <div class="row"><span class="k">持卡人</span><span class="v">{{ holder || '—' }} · 卡号后 4 位 {{ cardTail }}</span></div>
        <div class="row"><span class="k">核销景区</span><span class="v">{{ success.data.merchantName || merchantName || '—' }}</span></div>
        <div class="row"><span class="k">本次权益</span><span class="v">{{ benefit || '—' }}</span></div>
        <div class="row"><span class="k">对账</span><span class="v">已计入本月景区对账单</span></div>
      </div>
      <div class="note g">核销只记次数，检票时不算钱；结算按「次数 × 景区单价」出单，单卡封顶由财务在结算时核减。结算金额仅在景区管理员的「结算对账」中可见。</div>
      <div class="btnrow">
        <button class="btn-ghost" @click="goRecords">查看当日记录</button>
        <button class="btn-primary" @click="goHome">继续扫码</button>
      </div>
    </template>

    <template v-else-if="failure">
      <div class="result-icon" :class="isNetwork ? 'warn' : 'ng'">{{ isNetwork ? '!' : '✕' }}</div>
      <div class="result-title" :class="isNetwork ? 'warn' : 'ng'">{{ title }}</div>
      <div class="result-sub">{{ failure.msg || guide?.text }}</div>
      <div class="result-meta">
        <span class="tag" :class="isNetwork ? 'a' : 'r'">{{ isNetwork ? '未完成核销' : `错误码 ${failure.code}` }}</span>
        <span v-if="failure.pending" class="tag">卡号后 4 位 {{ failure.pending.cardNo.slice(-4) }}</span>
        <span v-if="failure.pending?.verifyType === 1" class="tag">扫码</span>
        <span v-else-if="failure.pending?.verifyType === 2" class="tag">手输卡号</span>
      </div>

      <div class="card" style="margin-top: 14px">
        <div class="ttl">给检票员的下一步</div>
        <div class="guide">{{ guide?.guide }}</div>
      </div>

      <div class="card">
        <div class="ttl">其他常见原因</div>
        <table class="tbl">
          <thead><tr><th style="width: 34%">原因</th><th>给检票员的提示</th></tr></thead>
          <tbody>
            <tr v-for="o in others" :key="o.code"><td>{{ o.cause }}</td><td>{{ o.text }}</td></tr>
          </tbody>
        </table>
      </div>

      <div class="note">失败提示说清原因 + 给出下一步；处理后手动返回，本页不会自动跳转。</div>
      <div class="btnrow">
        <button class="btn-ghost" @click="goRecords">查看当日记录</button>
        <button class="btn-primary" @click="goHome">重新扫码</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.result {
  padding-top: 0;
}
.center {
  text-align: center;
}
.btnrow {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-top: 12px;
}
.result-icon.warn,
.result-title.warn {
  background: var(--yq-amber);
}
.result-title.warn {
  background: none;
  color: var(--yq-amber);
}
.guide {
  font-size: 16px;
  line-height: 1.6;
  font-weight: 600;
}
</style>
