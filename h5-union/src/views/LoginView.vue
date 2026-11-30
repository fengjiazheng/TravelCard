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
import { backToMiniprogram, whenMiniprogramEnv } from '../utils/miniprogram'

const route = useRoute()
const router = useRouter()

const form = reactive({ mobile: '', smsCode: '' })
const errors = reactive({ mobile: '', smsCode: '' })
const errorMsg = ref('')
const sending = ref(false)
const submitting = ref(false)

/** 在微信小程序的 web-view 里打开时，底部才显示「个人购卡请返回小程序首页」 */
const inMiniprogram = ref(false)
const goingBack = ref(false)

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

/** 回到小程序（wx.miniProgram.navigateBack）；跳不了时提示用左上角的返回 */
async function onBackToMiniprogram(): Promise<void> {
  if (goingBack.value) return
  goingBack.value = true
  try {
    const ok = await backToMiniprogram()
    if (!ok) toast('请点击左上角返回小程序')
  } finally {
    goingBack.value = false
  }
}

onMounted(() => {
  const fromPath = route.params.inviteCode
  if (typeof fromPath === 'string' && fromPath) saveInviteCode(fromPath)
  code.value = inviteCode()
  // 已经登录过的旧 token 在登录页清掉，避免带着失效身份进列表
  clearChannelSession()
  // 只在微信小程序的 web-view 里才显示「返回小程序首页」；普通浏览器里不渲染、不加载外部脚本
  whenMiniprogramEnv().then((yes) => {
    inMiniprogram.value = yes
  })
})

onBeforeUnmount(stopCountdown)

defineExpose({ submit, onSendSms, code, countdown, form, onBackToMiniprogram, inMiniprogram })
</script>

<template>
  <div class="page login">
    <PageHeader title="工会团购" :back="false" brand />
    <p class="lead">用建档时登记的手机号登录</p>

    <form class="card" @submit.prevent="submit">
      <div class="field">
        <label for="mobile">手机号</label>
        <input id="mobile" v-model="form.mobile" inputmode="numeric" autocomplete="tel" maxlength="11" placeholder="11 位手机号" />
        <div v-if="errors.mobile" class="err">{{ errors.mobile }}</div>
      </div>
      <div class="field">
        <label for="sms">验证码</label>
        <div class="field-row">
          <input id="sms" v-model="form.smsCode" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="6 位验证码" />
          <button type="button" class="btn-sm" :disabled="sending || countdown > 0" @click="onSendSms">
            {{ sending ? '发送中…' : countdown > 0 ? countdownText : '获取验证码' }}
          </button>
        </div>
        <div v-if="errors.smsCode" class="err">{{ errors.smsCode }}</div>
      </div>
      <div v-if="errorMsg" class="form-error">{{ errorMsg }}</div>
      <button type="submit" class="btn-primary" :disabled="submitting">{{ submitting ? '登录中…' : '登录' }}</button>
    </form>

    <div v-if="maskedCode" class="muted invite">邀请码 <span class="num">{{ maskedCode }}</span></div>

    <!-- 只在微信小程序的 web-view 里出现：个人购卡的用户走错了入口，从这里回小程序 -->
    <div v-if="inMiniprogram" class="mp-back-wrap">
      <button type="button" class="mp-back" @click="onBackToMiniprogram">
        <span>个人购卡请返回小程序首页</span>
        <i class="chev" aria-hidden="true">›</i>
      </button>
    </div>
  </div>
</template>

<style scoped>
.login {
  /* 一列到底：web-view 里的「返回小程序首页」贴在首屏底部 */
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  padding-bottom: calc(24px + env(safe-area-inset-bottom));
}
.lead {
  margin: 0 0 16px;
  font-size: var(--fs-h1);
  font-weight: 600;
  line-height: 1.3;
  color: var(--yq-text);
}
.invite {
  text-align: center;
}
/* 返回小程序首页：贴在首屏底部（内容长时紧跟在内容后）；石青色、≥44px 可点区域、右侧「›」；只在 web-view 里出现 */
.mp-back-wrap {
  margin-top: auto;
  padding-top: 16px;
}
.mp-back {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  width: 100%;
  min-height: 48px;
  padding: 12px 16px;
  border: none;
  border-radius: var(--r);
  background: transparent;
  color: var(--yq-ink);
  font-family: inherit;
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.3;
  cursor: pointer;
}
.mp-back:active {
  background: var(--yq-fill);
}
.mp-back .chev {
  font-style: normal;
  font-size: 24px;
  line-height: 1;
}
</style>
