<script setup lang="ts">
// V1 登录（文档 4.2 V1）：账号 4~20 位字母数字、密码 8~20 位 → POST /verify/login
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
  <div class="page login">
    <div class="brand">
      <div class="brand-icon">✓</div>
      <h2>景区核销端</h2>
      <p>扫码 → 确认，两步完成 · 语音播报</p>
    </div>

    <form class="card" @submit.prevent="submit">
      <div class="field">
        <label for="account">账号</label>
        <input id="account" v-model="form.account" autocomplete="username" autocapitalize="off" placeholder="运营创建的账号" maxlength="20" />
        <div v-if="errors.account" class="err">{{ errors.account }}</div>
      </div>
      <div class="field">
        <label for="password">密码</label>
        <input id="password" v-model="form.password" type="password" autocomplete="current-password" placeholder="8~20 位" maxlength="20" />
        <div v-if="errors.password" class="err">{{ errors.password }}</div>
      </div>
      <div v-if="errorMsg" class="form-error">{{ errorMsg }}</div>
      <button type="submit" class="btn-primary btn-big" :disabled="submitting">
        {{ submitting ? '登录中…' : '登录核销端' }}
      </button>
    </form>

    <div class="note">请使用运营在后台「核销员管理」里创建的账号（不是运营后台的登录账号），每个账号绑定唯一景区；首次登录须修改初始密码。忘记密码请联系运营重置。</div>
  </div>
</template>

<style scoped>
.login {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-height: 100%;
}
.brand {
  text-align: center;
  margin: 12px 0 18px;
}
.brand-icon {
  width: 64px;
  height: 64px;
  border-radius: 18px;
  margin: 0 auto 10px;
  background: var(--yq-blue);
  color: #fff;
  font-size: 36px;
  font-weight: 900;
  display: flex;
  align-items: center;
  justify-content: center;
}
.brand h2 {
  margin: 0 0 4px;
  font-size: 24px;
  color: var(--yq-deep);
}
.brand p {
  margin: 0;
  color: var(--yq-muted);
  font-size: 14px;
}
</style>
