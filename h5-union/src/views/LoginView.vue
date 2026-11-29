<script setup lang="ts">
// G0 入口 / 登录（文档 4.3 G0）：入口链接 /gh/{inviteCode}，从路径参数读邀请码存 localStorage；手机号验证码登录
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import { login, sendSms } from '../api/auth'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { isValidMobile, isValidSmsCode, maskInviteCode } from '../utils/validate'
import { TOKEN_KEY, clearChannelSession, inviteCode, saveChannelInfo, saveInviteCode } from '../utils/session'
import { toast } from '../utils/feedback'

const route = useRoute()
const router = useRouter()

const form = reactive({ mobile: '', smsCode: '' })
const errors = reactive({ mobile: '', smsCode: '' })
const errorMsg = ref('')
const sending = ref(false)
const submitting = ref(false)

/** 当前邀请码：路径参数优先并写入 localStorage；走 /login 时沿用 localStorage 里的值 */
const code = ref('')
const maskedCode = computed(() => maskInviteCode(code.value))

/** 倒计时（秒）：优先用接口返回的 resendAfter，默认 60 */
const countdown = ref(0)
const countdownText = computed(() => `${countdown.value} 秒后重发`)
let timer: ReturnType<typeof setInterval> | null = null

function startCountdown(seconds: number): void {
  stopCountdown()
  countdown.value = Math.max(0, seconds)
  if (countdown.value <= 0) return
  timer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) stopCountdown()
  }, 1000)
}

function stopCountdown(): void {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

async function onSendSms(): Promise<void> {
  if (sending.value || countdown.value > 0) return
  errors.mobile = ''
  errorMsg.value = ''
  if (!isValidMobile(form.mobile)) {
    errors.mobile = '请输入 11 位手机号'
    return
  }
  if (!code.value) {
    errorMsg.value = '链接无效，请联系运营'
    return
  }
  sending.value = true
  try {
    const res = await sendSms(form.mobile.trim(), code.value)
    toast('验证码已发送')
    startCountdown(res?.resendAfter ?? 60)
  } catch (e) {
    // 1001（手机号未建档 / 邀请码无效 / 发送过于频繁）：直接展示 msg，并停止倒计时
    errorMsg.value = apiErrorMessage(e)
    stopCountdown()
  } finally {
    sending.value = false
  }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  errors.mobile = ''
  errors.smsCode = ''
  errorMsg.value = ''
  const okMobile = isValidMobile(form.mobile)
  errors.mobile = okMobile ? '' : '请输入 11 位手机号'
  const okCode = isValidSmsCode(form.smsCode)
  errors.smsCode = okCode ? '' : '验证码为 6 位数字'
  if (!okMobile || !okCode) return
  if (!code.value) {
    errorMsg.value = '链接无效，请联系运营'
    return
  }
  submitting.value = true
  try {
    const res = await login(form.mobile.trim(), form.smsCode.trim(), code.value)
    localStorage.setItem(TOKEN_KEY, res.token)
    saveChannelInfo({ channelName: res.channelName, contactName: res.contactName, channelId: res.channelId })
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect ? route.query.redirect : '/'
    router.replace(redirect)
  } catch (e) {
    const errCode = apiErrorCode(e)
    if (errCode === 2003) errorMsg.value = '验证码错误或已过期，请重新获取'
    else errorMsg.value = apiErrorMessage(e)
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  const fromPath = route.params.inviteCode
  if (typeof fromPath === 'string' && fromPath) saveInviteCode(fromPath)
  code.value = inviteCode()
  // 已经登录过的旧 token 在登录页清掉，避免带着失效身份进列表
  clearChannelSession()
})

onBeforeUnmount(stopCountdown)

defineExpose({ submit, onSendSms, code, countdown, form })
</script>

<template>
  <div class="page">
    <PageHeader title="工会团购" :back="false" />
    <div class="card banner">
      <div class="ttl" style="font-size: 18px">工会团购 · 企业采购</div>
      <div class="muted">对公转账 · 支持专票 · 1 万张起 ¥88 / 张　工会干事不装 App，H5 即用</div>
      <div v-if="maskedCode" class="muted" style="margin-top: 4px">邀请码 {{ maskedCode }}</div>
    </div>

    <form class="card" @submit.prevent="submit">
      <div class="ttl">经办人登录</div>
      <div class="field">
        <label for="mobile">手机号（建档时登记的经办人手机号）</label>
        <input id="mobile" v-model="form.mobile" inputmode="numeric" autocomplete="tel" maxlength="11" placeholder="11 位手机号" />
        <div v-if="errors.mobile" class="err">{{ errors.mobile }}</div>
      </div>
      <div class="field">
        <label for="sms">验证码</label>
        <div class="field-row">
          <input id="sms" v-model="form.smsCode" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="6 位验证码" />
          <button type="button" class="btn-sm ghost" :disabled="sending || countdown > 0" @click="onSendSms">
            {{ sending ? '发送中…' : countdown > 0 ? countdownText : '获取验证码' }}
          </button>
        </div>
        <div v-if="errors.smsCode" class="err">{{ errors.smsCode }}</div>
      </div>
      <div v-if="errorMsg" class="form-error">{{ errorMsg }}</div>
      <button type="submit" class="btn-primary btn-big" :disabled="submitting">{{ submitting ? '登录中…' : '登录并查看团购单' }}</button>
      <div class="muted" style="text-align: center; margin-top: 8px">登录后仅可见本单位的团购单</div>
    </form>

    <div class="note">账号由运营在后台「工会管理」为单位建档（单位名称 + 经办人手机号）后开通；入口链接由运营发给工会经办人。单位名称在登录成功后显示。</div>
  </div>
</template>

<style scoped>
.banner {
  background: linear-gradient(135deg, #e3f0fd, #f5f9ff);
  border-color: #cfe3f9;
}
</style>
