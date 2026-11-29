<script setup lang="ts">
// V1a 首次登录改密（文档 4.2 V1a）：8~20 位且同时含字母和数字、两次一致 → POST /verify/password → 清登录态回 V1
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { changePassword } from '../api/auth'
import { clearSession, hasToken, loginInfo } from '../utils/session'
import { apiErrorMessage } from '../utils/verify-status'
import { isValidNewPassword } from '../utils/validate'
import { toast } from '../utils/feedback'
import PageHeader from '../components/PageHeader.vue'

const router = useRouter()
const info = loginInfo()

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
    <PageHeader title="首次登录改密" :back="false" right-text="重新登录" @right="relogin" />
    <div class="card banner">
      <div class="ttl">首次登录，请修改密码</div>
      <div v-if="info.merchantName" class="muted">绑定景区：{{ info.merchantName }}{{ info.realName ? ` · ${info.realName}` : '' }}</div>
    </div>

    <form class="card" @submit.prevent="submit">
      <div class="field">
        <label for="new-password">新密码</label>
        <input id="new-password" v-model="form.password" type="password" autocomplete="new-password" placeholder="8~20 位，含字母和数字" maxlength="20" />
        <div v-if="errors.password" class="err">{{ errors.password }}</div>
      </div>
      <div class="field">
        <label for="confirm-password">确认新密码</label>
        <input id="confirm-password" v-model="form.confirm" type="password" autocomplete="new-password" placeholder="再输入一次" maxlength="20" />
        <div v-if="errors.confirm" class="err">{{ errors.confirm }}</div>
      </div>
      <div v-if="errorMsg" class="form-error">{{ errorMsg }}</div>
      <button type="submit" class="btn-primary btn-big" :disabled="submitting">{{ submitting ? '提交中…' : '确认修改' }}</button>
    </form>

    <div class="note">修改后需用新密码重新登录。忘记密码不提供自助找回，由运营在后台「核销员管理」重置。</div>
  </div>
</template>

<style scoped>
.banner {
  background: linear-gradient(135deg, #e3f0fd, #f5f9ff);
  border-color: #cfe3f9;
}
</style>
