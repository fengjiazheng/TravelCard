<script setup lang="ts">
// V3 核对持卡人：查卡数据只用于人工核对，最终结果以 POST /verify 为准
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import { submitVerify, type VerifyResultData } from '../api/verify'
import { clearPending, clearResult, getPending, setResult, type PendingVerify } from '../store/verify-flow'
import { markMustChangePwd } from '../utils/session'
import { apiErrorCode, apiErrorMessage, benefitText, formatTimeOnly, holderText, isNetworkCode, remainText } from '../utils/verify-status'
import { unlockVoice, speak } from '../utils/voice'
import { busyToast, networkDialog, toast } from '../utils/feedback'

const router = useRouter()

const pending = ref<PendingVerify | null>(null)
const submitting = ref(false)

const card = computed(() => pending.value?.card ?? null)
const holder = computed(() => holderText(card.value))
const cardNoTail = computed(() => card.value?.cardNoTail ?? pending.value?.cardNo.slice(-4) ?? '')
const methodText = computed(() => (pending.value?.verifyType === 1 ? '动态码校验通过' : '手输查卡'))
const benefit = computed(() => benefitText(card.value))
const expireDate = computed(() => card.value?.expireDate || '—')
const verifiedToday = computed(() => !!card.value?.verifiedToday)
const lastVerifyText = computed(() => (card.value?.lastVerifyTime ? formatTimeOnly(card.value.lastVerifyTime) : ''))
/** 年度剩余次数：有值才显示这一行 */
const remainVisible = computed(() => card.value?.remainThisYear !== null && card.value?.remainThisYear !== undefined && card.value !== null)
const remain = computed(() => remainText(card.value?.remainThisYear))

onMounted(() => {
  const p = getPending()
  if (!p) {
    // 刷新 / 直接打开 /confirm 丢了数据：回首页，不白屏
    toast('请先扫码或手输卡号')
    router.replace('/')
    return
  }
  pending.value = p
  clearResult()
})

function back(): void {
  clearPending()
  router.replace('/')
}

async function confirm(): Promise<void> {
  const p = pending.value
  if (!p || submitting.value) return
  submitting.value = true
  // 在用户手势内解锁语音（浏览器自动播放限制）
  unlockVoice()
  try {
    const data = await submitVerify({
      cardNo: p.cardNo,
      dynamicCode: p.verifyType === 1 ? p.dynamicCode ?? null : null,
      verifyType: p.verifyType,
      requestId: p.requestId,
    })
    const outcome: { ok: true; data: VerifyResultData; pending: PendingVerify } = { ok: true, data, pending: p }
    setResult(outcome)
    clearPending()
    speak('核销成功')
    router.replace('/result')
  } catch (e) {
    const code = apiErrorCode(e)
    if (isNetworkCode(code)) {
      // 超时 / 网络错误：按「网络异常」处理并提示登记，不得显示为「核销失败」
      clearPending()
      await networkDialog()
      router.replace('/')
      return
    }
    if (code === 2004) {
      markMustChangePwd()
      router.push('/change-password')
      return
    }
    if (code === 2001) {
      router.push('/login')
      return
    }
    if (code === 9001) {
      busyToast()
      return
    }
    setResult({ ok: false, code: code ?? 9001, msg: apiErrorMessage(e), pending: p })
    clearPending()
    speak('核销失败')
    router.replace('/result')
  } finally {
    submitting.value = false
  }
}

defineExpose({ confirm })
</script>

<template>
  <div class="page confirm">
    <PageHeader title="核对持卡人" />
    <template v-if="card">
      <section class="holder">
        <div class="holder-name">{{ holder || '—' }}</div>
        <div class="holder-card">卡号 <span class="num">…{{ cardNoTail }}</span></div>
        <div class="holder-method">{{ methodText }}</div>
      </section>

      <div class="card">
        <div class="row"><span class="k">有效期至</span><span class="v num">{{ expireDate }}</span></div>
        <div class="row"><span class="k">本景区权益</span><span class="v">{{ benefit || '—' }}</span></div>
        <div class="row">
          <span class="k">今日本景区</span>
          <span class="v" :class="verifiedToday ? 'text-danger' : 'text-ok'">
            {{ verifiedToday ? `已核销${lastVerifyText ? ` ${lastVerifyText}` : ''}` : '未核销 ✓' }}
          </span>
        </div>
        <div v-if="remainVisible" class="row"><span class="k">年度剩余</span><span class="v num">{{ remain }}</span></div>
      </div>

      <div class="dock">
        <p class="check-hint">请核对姓名与游客本人一致</p>
        <button type="button" class="btn-primary btn-big" :disabled="submitting" @click="confirm">
          {{ submitting ? '核销中' : '确认核销' }}
        </button>
        <button type="button" class="btn-ghost" :disabled="submitting" @click="back">取消，重新扫码</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
/* 名字最大：脱敏姓名 56px，全端只有这一处 */
.holder {
  padding: 28px 16px 20px;
  margin-bottom: 12px;
  text-align: center;
}
.holder-name {
  font-size: var(--fs-display);
  font-weight: 600;
  line-height: 1.15;
  letter-spacing: 0.04em;
  color: var(--yq-text);
  word-break: break-all;
}
.holder-card {
  margin-top: 12px;
  font-size: var(--fs-h2);
  color: var(--yq-text);
}
.holder-method {
  margin-top: 4px;
  font-size: var(--fs-small);
  color: var(--yq-stone);
}
.check-hint {
  margin: 0;
  font-size: var(--fs-body);
  text-align: center;
  color: var(--yq-text);
}
</style>
