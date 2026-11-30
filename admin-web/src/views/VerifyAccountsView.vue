<script setup lang="ts">
// B7 核销员管理：#73 列表、#74 新增（初始密码只显示一次）、#75 重置密码 / 启停（停用二次确认）
import { onMounted, reactive, ref } from 'vue'
import { fetchMerchants, type Merchant } from '../api/merchant'
import { createVerifyAccount, fetchVerifyAccounts, verifyAccountAction, type VerifyAccount } from '../api/verifyAccount'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { VERIFY_ROLE_OPTIONS, verifyRoleText } from '../utils/ops'
import { formatDateTime } from '../utils/format'
import { confirmBox, showApiError, success } from '../utils/feedback'

const filters = reactive({ merchantId: '' as number | '', role: '' as number | '', status: '' as number | '' })
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const rows = ref<VerifyAccount[]>([])
const merchantOptions = ref<Merchant[]>([])

async function loadMerchants(): Promise<void> {
  try {
    const page = await fetchMerchants({ pageNo: 1, pageSize: 100 })
    merchantOptions.value = page?.list ?? []
  } catch {
    merchantOptions.value = []
  }
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchVerifyAccounts({ pageNo: pageNo.value, pageSize: pageSize.value, merchantId: filters.merchantId, role: filters.role, status: filters.status })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await load(); return }
    rows.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '核销员列表加载失败')
  } finally {
    loading.value = false
  }
}

function search(): void {
  toFirstPage()
  load()
}

function resetFilters(): void {
  Object.assign(filters, { merchantId: '', role: '', status: '' })
  search()
}

// ---- 新增 ----
const visible = ref(false)
const saving = ref(false)
const form = reactive({ account: '', realName: '', merchantId: '' as number | '', role: 1 })
const errors = reactive({ account: '', realName: '', merchantId: '', role: '' })
const formError = ref('')

function openCreate(): void {
  Object.assign(form, { account: '', realName: '', merchantId: filters.merchantId === '' ? merchantOptions.value[0]?.id ?? '' : filters.merchantId, role: 1 })
  clearErrors()
  formError.value = ''
  visible.value = true
}

function clearErrors(): void {
  errors.account = ''
  errors.realName = ''
  errors.merchantId = ''
  errors.role = ''
}

function validate(): boolean {
  clearErrors()
  if (!/^[A-Za-z0-9]{4,20}$/.test(form.account.trim())) errors.account = '账号须为 4~20 位字母或数字'
  if (!form.realName.trim()) errors.realName = '请输入姓名'
  if (form.merchantId === '') errors.merchantId = '请选择景区'
  if (![1, 2].includes(form.role)) errors.role = '请选择角色'
  return !errors.account && !errors.realName && !errors.merchantId && !errors.role
}

/** 初始密码只显示一次 */
const pwdVisible = ref(false)
const pwdText = ref('')
const pwdTitle = ref('初始密码')
const copied = ref(false)

function showPassword(title: string, pwd: string): void {
  pwdTitle.value = title
  pwdText.value = pwd || '没有拿到初始密码，请重置密码后再试'
  copied.value = false
  pwdVisible.value = true
}

async function copyPassword(): Promise<void> {
  try {
    await navigator.clipboard.writeText(pwdText.value)
    copied.value = true
    success('已复制')
  } catch {
    copied.value = false
  }
}

async function submit(): Promise<void> {
  if (saving.value) return
  formError.value = ''
  if (!validate()) return
  saving.value = true
  try {
    const res = await createVerifyAccount({ account: form.account.trim(), realName: form.realName.trim(), merchantId: Number(form.merchantId), role: form.role })
    success('核销员账号已创建')
    visible.value = false
    showPassword('初始密码', res?.initialPassword ?? '')
    await load()
  } catch (e) {
    formError.value = showApiError(e, '创建失败')
  } finally {
    saving.value = false
  }
}

// ---- 操作 ----
async function resetPwd(row: VerifyAccount): Promise<void> {
  const ok = await confirmBox(`重置「${row.account}」的密码？重置后会生成新的初始密码。`, '重置密码', { type: 'warning' })
  if (!ok) return
  try {
    const res = await verifyAccountAction(row.id, 'reset_pwd')
    success('密码已重置')
    showPassword('新的初始密码', res?.initialPassword ?? '')
    await load()
  } catch (e) {
    showApiError(e, '重置失败')
  }
}

async function toggle(row: VerifyAccount): Promise<void> {
  const next = row.status === 1 ? 0 : 1
  const ok = await confirmBox(next === 0 ? `确认停用「${row.account}」？停用后立即无法登录。` : `确认启用「${row.account}」？`, next === 0 ? '停用账号' : '启用账号', { type: 'warning' })
  if (!ok) return
  try {
    await verifyAccountAction(row.id, next === 0 ? 'disable' : 'enable')
    success(next === 0 ? '已停用' : '已启用')
    await load()
  } catch (e) {
    showApiError(e, '操作失败')
  }
}

onMounted(() => {
  loadMerchants()
  load()
})

defineExpose({ load, openCreate, submit, resetPwd, toggle, copyPassword, form, pwdVisible, pwdText })
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-form inline :model="filters" class="toolbar-filters" @submit.prevent="search">
        <el-form-item label="景区">
          <el-select v-model="filters.merchantId" clearable filterable placeholder="全部" style="width: 180px" @change="search">
            <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="filters.role" clearable placeholder="全部" style="width: 130px" @change="search">
            <el-option v-for="o in VERIFY_ROLE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.status" clearable placeholder="全部" style="width: 110px" @change="search">
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
        </el-form-item>
      </el-form>
      <div class="toolbar-actions">
        <el-button @click="resetFilters">重置</el-button>
        <el-button type="primary" @click="openCreate">新增核销员</el-button>
      </div>
    </div>

    <section class="panel">
      <el-table :data="rows" v-loading="loading" empty-text="没有符合条件的核销员">
        <el-table-column label="账号" min-width="140">
          <template #default="{ row }"><span class="num">{{ row.account }}</span></template>
        </el-table-column>
        <el-table-column prop="realName" label="姓名" width="110" />
        <el-table-column prop="merchantName" label="景区" min-width="140" />
        <el-table-column label="角色" width="110">
          <template #default="{ row }">{{ verifyRoleText(row.role) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }"><StatusTag :text="row.status === 1 ? '启用' : '停用'" :type="row.status === 1 ? 'success' : 'danger'" /></template>
        </el-table-column>
        <el-table-column label="初始密码" width="90">
          <template #default="{ row }"><StatusTag :text="row.pwdChanged ? '已改' : '未改'" :type="row.pwdChanged ? 'success' : 'warning'" /></template>
        </el-table-column>
        <el-table-column label="最近登录" width="150">
          <template #default="{ row }"><span class="num">{{ formatDateTime(row.lastLoginTime) || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="resetPwd(row)">重置密码</el-button>
            <el-button link :type="row.status === 1 ? 'danger' : 'primary'" @click="toggle(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="load" />
    </section>

    <!-- 新增 -->
    <el-dialog v-model="visible" title="新增核销员" width="480px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="账号" required :error="errors.account"><el-input v-model="form.account" maxlength="20" placeholder="4~20 位字母数字" /></el-form-item>
        <el-form-item label="姓名" required :error="errors.realName"><el-input v-model="form.realName" maxlength="20" /></el-form-item>
        <el-form-item label="景区" required :error="errors.merchantId">
          <el-select v-model="form.merchantId" filterable placeholder="请选择" style="width: 100%">
            <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="角色" required :error="errors.role">
          <el-radio-group v-model="form.role">
            <el-radio v-for="o in VERIFY_ROLE_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <div v-if="formError" class="form-error" role="alert">{{ formError }}</div>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">创建</el-button>
      </template>
    </el-dialog>

    <!-- 初始密码（只显示一次） -->
    <el-dialog v-model="pwdVisible" :title="pwdTitle" width="420px" :close-on-click-modal="false">
      <div class="pwd-box">
        <div class="pwd-text num">{{ pwdText }}</div>
        <el-button type="primary" plain @click="copyPassword">{{ copied ? '已复制' : '复制' }}</el-button>
      </div>
      <p class="pwd-note">请当场交付本人，关闭后不再显示。</p>
      <template #footer><el-button type="primary" @click="pwdVisible = false">我已交付</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.pwd-box {
  display: flex;
  align-items: center;
  gap: 12px;
}
.pwd-text {
  flex: 1;
  font-size: 28px;
  font-weight: 600;
  letter-spacing: 4px;
  text-align: center;
  padding: 14px;
  background: var(--yq-paper);
  border-radius: 4px;
  color: var(--yq-text);
}
.pwd-note {
  margin: 12px 0 0;
  font-size: var(--fs-small);
  color: var(--yq-text-3);
}
</style>
