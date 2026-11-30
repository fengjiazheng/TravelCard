<script setup lang="ts">
// V1 登录：账号 4~20 位字母数字、密码 8~20 位 → POST /verify/login
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/auth'
import { saveSession } from '../utils/session'
import { apiErrorCode, apiErrorMessage } from '../utils/verify-status'
import { isValidAccount, isValidPasswordLength } from '../utils/validate'

const route = useRoute()
const router = useRouter()

const form = reactive({ account: '', password: '' })
const errors = reactive({ account: '', password: '' })
const errorMsg = ref('')
const submitting = ref(false)

function validate(): boolean {
  const account = form.account.trim()
  errors.account = isValidAccount(account) ? '' : '账号为 4~20 位字母或数字'
  errors.password = isValidPasswordLength(form.password) ? '' : '密码为 8~20 位'
  return !errors.account && !errors.password
}

async function submit(): Promise<void> {
  if (submitting.value) return
  errorMsg.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    const res = await login(form.account.trim(), form.password)
    saveSession({
      token: res.token,
      mustChangePwd: !!res.mustChangePwd,
      merchantId: res.merchantId,
      merchantName: res.merchantName,
      role: res.role,
      realName: res.realName,
    })
    if (res.mustChangePwd) {
      router.replace('/change-password')
      return
    }
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect ? route.query.redirect : '/'
    router.replace(redirect)
  } catch (e) {
    const code = apiErrorCode(e)
    const msg = apiErrorMessage(e)
    if (code === 2005) {
      // 账号或密码错误统一提示；后端 msg 带锁定信息时直接展示
      errorMsg.value = /锁/.test(msg) ? msg : '账号或密码错误'
    } else if (code === 2002) {
      errorMsg.value = '账号已停用，请联系运营'
    } else {
      errorMsg.value = msg
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login">
    <div class="login-head on-ink">
      <span class="gate" aria-hidden="true" />
      <span class="brand">阳泉文旅卡</span>
      <h1>景区核销端</h1>
    </div>

    <div class="page login-body">
      <form class="card" @submit.prevent="submit">
        <div class="field">
          <label for="account">账号</label>
          <input id="account" v-model="form.account" autocomplete="username" autocapitalize="off" placeholder="请输入账号" maxlength="20" />
          <div v-if="errors.account" class="err">{{ errors.account }}</div>
        </div>
        <div class="field">
          <label for="password">密码</label>
          <input id="password" v-model="form.password" type="password" autocomplete="current-password" placeholder="请输入密码" maxlength="20" />
          <div v-if="errors.password" class="err">{{ errors.password }}</div>
        </div>
        <div v-if="errorMsg" class="form-error" role="alert">{{ errorMsg }}</div>
        <button type="submit" class="btn-primary btn-big" :disabled="submitting">{{ submitting ? '登录中' : '登录' }}</button>
      </form>
      <p class="hint center">忘记密码请联系运营重置</p>
    </div>
  </div>
</template>

<style scoped>
.login {
  min-height: 100%;
}
.login-head {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: calc(40px + env(safe-area-inset-top)) 16px 36px;
  background: var(--yq-ink);
  color: var(--yq-white);
}
/* 品牌券门小标：朱砂轮廓，全端只在这里出现 */
.gate {
  width: 28px;
  height: 42px;
  border: 3px solid var(--yq-cinnabar);
  border-bottom: 0;
  border-radius: 14px 14px 0 0;
}
.brand {
  font-size: var(--fs-small);
  color: var(--yq-on-ink);
}
.login-head h1 {
  margin: 0;
  font-size: var(--fs-h1);
  font-weight: 600;
  line-height: 1.3;
  color: var(--yq-white);
}
.login-body {
  padding-top: 24px;
}
.login-body .card {
  padding: 20px 16px 16px;
}
.login-body .hint {
  margin: 0;
}
</style>
