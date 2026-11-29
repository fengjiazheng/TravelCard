<script setup lang="ts">
// 后台登录：POST /admin/auth/login → 写 token / roleCode / name / account → 跳 redirect 或 /
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/auth'
import { saveAdminSession } from '../utils/session'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'

const route = useRoute()
const router = useRouter()

const form = reactive({ account: '', password: '' })
const errors = reactive({ account: '', password: '' })
const errorMsg = ref('')
const submitting = ref(false)

function validate(): boolean {
  errors.account = form.account.trim() ? '' : '请输入账号'
  errors.password = form.password ? '' : '请输入密码'
  return !errors.account && !errors.password
}

async function submit(): Promise<void> {
  if (submitting.value) return
  errorMsg.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    const res = await login(form.account.trim(), form.password)
    if (!res || !res.token) {
      errorMsg.value = '登录失败，请稍后重试'
      return
    }
    saveAdminSession({ token: res.token, roleCode: res.roleCode ?? '', name: res.name })
    // 顶栏显示「账号名 角色」用
    if (res.account) localStorage.setItem('yq.admin.account', res.account)
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect ? route.query.redirect : '/'
    router.replace(redirect)
  } catch (e) {
    const code = apiErrorCode(e)
    errorMsg.value = code === 2005 ? '账号或密码错误' : apiErrorMessage(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login">
    <section class="login-brand on-ink">
      <span class="login-gate" aria-hidden="true" />
      <h1>阳泉文旅卡</h1>
      <p>运营后台：审核、订单、结算，每天要处理的事都在这里。</p>
    </section>
    <section class="login-form">
      <form class="login-card" @submit.prevent="submit">
        <h2>登录</h2>
        <el-form label-position="top" @submit.prevent>
          <el-form-item label="账号" :error="errors.account">
            <el-input v-model="form.account" autocomplete="username" placeholder="请输入账号" />
          </el-form-item>
          <el-form-item label="密码" :error="errors.password">
            <el-input v-model="form.password" type="password" show-password autocomplete="current-password" placeholder="请输入密码" />
          </el-form-item>
        </el-form>
        <div v-if="errorMsg" class="form-error" role="alert">{{ errorMsg }}</div>
        <el-button type="primary" class="login-btn" native-type="submit" :loading="submitting">登录</el-button>
        <p class="login-foot">忘记密码请联系超级管理员</p>
      </form>
    </section>
  </div>
</template>
