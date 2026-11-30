<script setup lang="ts">
// V1a 首次登录改密：顶部一句提示、两个密码框、规则一行；8~20 位且同时含字母和数字、两次一致 → POST /verify/password → 清登录态回 V1
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { changePassword } from '../api/auth'
import { clearSession, hasToken } from '../utils/session'
import { apiErrorMessage } from '../utils/verify-status'
import { isValidNewPassword } from '../utils/validate'
import { toast } from '../utils/feedback'
import PageHeader from '../components/PageHeader.vue'

const router = useRouter()

const form = reactive({ password: '', confirm: '' })
const errors = reactive({ password: '', confirm: '' })
const errorMsg = ref('')
const submitting = ref(false)

function validate(): boolean {
  errors.password = isValidNewPassword(form.password) ? '' : '新密码为 8~20 位，须同时包含字母和数字'
  errors.confirm = form.confirm === form.password ? '' : '两次输入的密码不一致'
  return !errors.password && !errors.confirm
}

async function submit(): Promise<void> {
  if (submitting.value) return
  errorMsg.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    await changePassword(form.password)
    clearSession()
    toast('密码已修改，请重新登录')
    router.replace('/login')
  } catch (e) {
    errorMsg.value = apiErrorMessage(e)
  } finally {
    submitting.value = false
  }
}

function relogin(): void {
  clearSession()
  router.replace('/login')
}

onMounted(() => {
  if (!hasToken()) router.replace('/login')
})
</script>

<template>
  <div class="page">
    <PageHeader title="设置新密码" :back="false" right-text="重新登录" @right="relogin" />
    <p class="lead">首次登录，请设置新密码</p>

    <form class="card pwd-card" @submit.prevent="submit">
      <div class="field">
        <label for="new-password">新密码</label>
        <input id="new-password" v-model="form.password" type="password" autocomplete="new-password" maxlength="20" />
        <div class="rule">8~20 位，含字母和数字</div>
        <div v-if="errors.password" class="err">{{ errors.password }}</div>
      </div>
      <div class="field">
        <label for="confirm-password">再输一次</label>
        <input id="confirm-password" v-model="form.confirm" type="password" autocomplete="new-password" maxlength="20" />
        <div v-if="errors.confirm" class="err">{{ errors.confirm }}</div>
      </div>
      <div v-if="errorMsg" class="form-error" role="alert">{{ errorMsg }}</div>
      <button type="submit" class="btn-primary btn-big" :disabled="submitting">{{ submitting ? '保存中' : '保存并重新登录' }}</button>
    </form>
  </div>
</template>

<style scoped>
.pwd-card {
  padding: 20px 16px 16px;
}
</style>
