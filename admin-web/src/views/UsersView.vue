<script setup lang="ts">
// B12 账号与权限（仅超管）：3.7 角色权限矩阵只读 + 后台账号列表 / 新增 / 编辑（#96 / #97）/ 重置密码（第五轮 B，初始密码只显示一次）
import { onMounted, reactive, ref } from 'vue'
import { fetchAdminUsers, resetAdminPassword, saveAdminUser, type AdminUserRow } from '../api/adminUser'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { ADMIN_ROLE_OPTIONS, ROLE_MATRIX, roleText } from '../utils/trade'
import { formatDateTime } from '../utils/format'
import { showApiError, success, confirmBox } from '../utils/feedback'
import { hasRole } from '../utils/roles'

const canEdit = hasRole('SUPER_ADMIN')
const { pageNo, pageSize, total, loading, retreatIfOverflowed } = usePaging()
const rows = ref<AdminUserRow[]>([])

async function load(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchAdminUsers({ pageNo: pageNo.value, pageSize: pageSize.value })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await load(); return }
    rows.value = page?.list ?? []
    total.value = page?.total ?? 0
  } catch (e) {
    showApiError(e, '账号列表加载失败')
  } finally {
    loading.value = false
  }
}

const visible = ref(false)
const saving = ref(false)
const form = reactive({ id: 0, name: '', account: '', roleCode: 'OPERATOR', status: 1 })
const formRef = ref()
const rules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  account: [{ required: true, message: '请输入账号', trigger: 'blur' }, { pattern: /^[A-Za-z0-9_]{3,30}$/, message: '账号须为 3~30 位字母、数字或下划线', trigger: 'blur' }],
  roleCode: [{ required: true, message: '请选择角色', trigger: 'change' }],
}
const error = ref('')

function openCreate(): void {
  Object.assign(form, { id: 0, name: '', account: '', roleCode: 'OPERATOR', status: 1 })
  error.value = ''
  visible.value = true
}

function openEdit(row: AdminUserRow): void {
  Object.assign(form, { id: row.id, name: row.name, account: row.account, roleCode: row.roleCode, status: row.status ?? 1 })
  error.value = ''
  visible.value = true
}

/** 停用 = 编辑 status=0（二次确认） */
async function toggleStatus(row: AdminUserRow): Promise<void> {
  const next = row.status === 1 ? 0 : 1
  const ok = await confirmBox(next === 0 ? `确认停用账号「${row.account}」？停用后立即生效。` : `确认启用账号「${row.account}」？`, '账号启停', { type: 'warning' })
  if (!ok) return
  try {
    await saveAdminUser({ id: row.id, name: row.name, account: row.account, roleCode: row.roleCode, status: next })
    success(next === 1 ? '已启用' : '已停用')
    await load()
  } catch (e) {
    showApiError(e, '操作失败')
  }
}

async function save(): Promise<void> {
  if (saving.value) return
  error.value = ''
  const valid = await formRef.value?.validate().then(() => true).catch(() => false)
  if (!valid) return
  if (form.id) {
    const ok = await confirmBox(`确认保存对「${form.account}」的修改？`, '编辑账号', { type: 'warning' })
    if (!ok) return
  }
  saving.value = true
  try {
    await saveAdminUser({ id: form.id || undefined, name: form.name.trim(), account: form.account.trim(), roleCode: form.roleCode, status: form.status })
    success(form.id ? '账号已更新' : '账号已创建')
    visible.value = false
    await load()
  } catch (e) {
    error.value = showApiError(e, '保存失败')
  } finally {
    saving.value = false
  }
}

// ---- 重置密码（第五轮 B）：二次确认 → 新初始密码只显示这一次 ----
const pwdVisible = ref(false)
const pwdText = ref('')
const pwdCopied = ref(false)
const resetting = ref(false)

async function resetPwd(row: AdminUserRow): Promise<void> {
  if (resetting.value || !canEdit) return
  const ok = await confirmBox(`重置「${row.account}」的密码？重置后会生成新的初始密码，对方需要重新登录。`, '重置密码', { type: 'warning' })
  if (!ok) return
  resetting.value = true
  try {
    const res = await resetAdminPassword(row.id)
    pwdText.value = res?.password || '没有拿到初始密码，请重置密码后再试'
    pwdCopied.value = false
    pwdVisible.value = true
  } catch (e) {
    showApiError(e, '重置失败')
  } finally {
    resetting.value = false
  }
}

async function copyPassword(): Promise<void> {
  try {
    await navigator.clipboard.writeText(pwdText.value)
    pwdCopied.value = true
    success('已复制')
  } catch {
    pwdCopied.value = false
  }
}

onMounted(load)

defineExpose({ load, openCreate, openEdit, toggleStatus, save, resetPwd, copyPassword, form, pwdVisible, pwdText })
</script>

<template>
  <div class="page">
    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">角色权限</h2>
      </div>
      <el-table :data="ROLE_MATRIX" class="matrix">
        <el-table-column prop="point" label="功能" min-width="280" />
        <el-table-column label="运营专员" width="110" align="center">
          <template #default="{ row }"><span class="check" :class="{ 'is-off': !row.operator }">{{ row.operator ? '✓' : '' }}</span></template>
        </el-table-column>
        <el-table-column label="财务" width="100" align="center">
          <template #default="{ row }"><span class="check" :class="{ 'is-off': !row.finance }">{{ row.finance ? '✓' : '' }}</span></template>
        </el-table-column>
        <el-table-column label="超级管理员" width="110" align="center">
          <template #default="{ row }"><span class="check">{{ row.super ? '✓' : '' }}</span></template>
        </el-table-column>
      </el-table>
    </section>

    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">后台账号</h2>
        <el-button v-if="canEdit" type="primary" @click="openCreate">新增账号</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" empty-text="暂无账号">
        <el-table-column prop="name" label="姓名" width="140" />
        <el-table-column label="账号" min-width="160">
          <template #default="{ row }"><span class="num">{{ row.account }}</span></template>
        </el-table-column>
        <el-table-column label="角色" width="130">
          <template #default="{ row }">{{ roleText(row.roleCode) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><StatusTag :text="row.status === 1 ? '启用' : '停用'" :type="row.status === 1 ? 'success' : 'danger'" /></template>
        </el-table-column>
        <el-table-column label="最近登录" width="170">
          <template #default="{ row }"><span class="num">{{ formatDateTime(row.lastLoginTime) || '—' }}</span></template>
        </el-table-column>
        <el-table-column v-if="canEdit" label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" :loading="resetting" @click="resetPwd(row)">重置密码</el-button>
            <el-button link :type="row.status === 1 ? 'danger' : 'primary'" @click="toggleStatus(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="load" />
    </section>

    <el-dialog v-model="visible" :title="form.id ? '编辑账号' : '新增账号'" width="460px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px" @submit.prevent>
        <el-form-item label="姓名" prop="name"><el-input v-model="form.name" maxlength="20" /></el-form-item>
        <el-form-item label="账号" prop="account"><el-input v-model="form.account" maxlength="30" :disabled="form.id !== 0" placeholder="3~30 位字母、数字或下划线" /></el-form-item>
        <el-form-item label="角色" prop="roleCode">
          <el-select v-model="form.roleCode" placeholder="请选择" style="width: 100%">
            <el-option v-for="o in ADMIN_ROLE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <div v-if="error" class="form-error" role="alert">{{ error }}</div>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 初始密码（只显示一次） -->
    <el-dialog v-model="pwdVisible" title="初始密码" width="420px" :close-on-click-modal="false">
      <div class="pwd-box">
        <div class="pwd-text num">{{ pwdText }}</div>
        <el-button type="primary" plain @click="copyPassword">{{ pwdCopied ? '已复制' : '复制' }}</el-button>
      </div>
      <p class="pwd-note">请当场交付本人，关闭后不再显示。</p>
      <template #footer><el-button type="primary" @click="pwdVisible = false">我已交付</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.matrix :deep(.el-table__cell) {
  padding-top: 8px;
  padding-bottom: 8px;
}
.matrix .check {
  font-weight: 600;
  color: var(--yq-ink);
}
.matrix .check.is-off {
  color: var(--yq-line);
}
.pwd-box {
  display: flex;
  align-items: center;
  gap: 12px;
}
.pwd-text {
  flex: 1;
  padding: 14px;
  font-size: 28px;
  font-weight: 600;
  letter-spacing: 4px;
  text-align: center;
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
