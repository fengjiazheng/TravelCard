<script setup lang="ts">
// B11 全局参数与审计日志：页签 ① 参数（#93 / #94，仅超管可改，须 superPassword）② 审计日志（#95，只读）
import { computed, onMounted, reactive, ref } from 'vue'
import { fetchAuditLogs, type AuditLog } from '../api/auditLog'
import { fetchParams, updateParam, type SysParam } from '../api/param'
import { usePaging } from '../composables/usePaging'
import { formatDateTime } from '../utils/format'
import { apiErrorCode } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { hasRole } from '../utils/roles'

const activeTab = ref<'params' | 'logs'>('params')
const canEdit = computed(() => hasRole('SUPER_ADMIN'))

// ================= ① 参数 =================
const params = ref<SysParam[]>([])
const paramsLoading = ref(false)
const keyword = ref('')

const filteredParams = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return params.value
  return params.value.filter((p) => p.paramKey.toLowerCase().includes(k) || (p.paramName ?? '').toLowerCase().includes(k))
})

async function loadParams(): Promise<void> {
  paramsLoading.value = true
  try {
    const list = await fetchParams()
    params.value = Array.isArray(list) ? list : []
  } catch (e) {
    showApiError(e, '参数加载失败')
  } finally {
    paramsLoading.value = false
  }
}

/** 范围值去掉多余的 .00：2.00 → 2，33.30 保留 */
function trimNum(v: string | number): string {
  const n = Number(v)
  return Number.isInteger(n) ? String(n) : String(v)
}

function rangeText(p: SysParam): string {
  if (p.minValue === null || p.minValue === undefined || p.minValue === '') return p.maxValue ? `≤ ${trimNum(p.maxValue)}` : '—'
  if (p.maxValue === null || p.maxValue === undefined || p.maxValue === '') return `≥ ${trimNum(p.minValue)}`
  return `${trimNum(p.minValue)} ~ ${trimNum(p.maxValue)}`
}

const editVisible = ref(false)
const editSaving = ref(false)
const editForm = reactive({ paramKey: '', paramName: '', value: '', superPassword: '', valueType: '', minValue: '' as string | number | null, maxValue: '' as string | number | null, description: '' })
const editErrors = reactive({ value: '', superPassword: '' })

function openEdit(p: SysParam): void {
  if (!canEdit.value) return
  Object.assign(editForm, { paramKey: p.paramKey, paramName: p.paramName, value: p.paramValue, superPassword: '', valueType: p.valueType ?? '', minValue: p.minValue ?? '', maxValue: p.maxValue ?? '', description: p.description ?? '' })
  editErrors.value = ''
  editErrors.superPassword = ''
  editVisible.value = true
}
/** 取值范围校验（数值型参数） */
function validateEdit(): boolean {
  editErrors.value = ''
  editErrors.superPassword = ''
  const v = editForm.value.trim()
  if (!v) {
    editErrors.value = '请输入参数值'
    return false
  }
  const isNumber = /^\d+(\.\d+)?$/.test(v)
  if (isNumber) {
    const n = Number(v)
    const min = editForm.minValue === '' || editForm.minValue === null ? null : Number(editForm.minValue)
    const max = editForm.maxValue === '' || editForm.maxValue === null ? null : Number(editForm.maxValue)
    if ((min !== null && Number.isFinite(min) && n < min) || (max !== null && Number.isFinite(max) && n > max)) {
      editErrors.value = `超出取值范围 ${rangeText(editForm as unknown as SysParam)}`
      return false
    }
  }
  if (!editForm.superPassword) {
    editErrors.superPassword = '请输入超管密码'
    return false
  }
  return true
}

async function submitEdit(): Promise<void> {
  if (editSaving.value) return
  if (!validateEdit()) return
  const ok = await confirmBox(`确认把「${editForm.paramName}」改为 ${editForm.value.trim()}？`, '修改参数', { type: 'warning' })
  if (!ok) return
  editSaving.value = true
  try {
    await updateParam(editForm.paramKey, { value: editForm.value.trim(), superPassword: editForm.superPassword })
    success('参数已修改')
    editVisible.value = false
    await loadParams()
  } catch (e) {
    const code = apiErrorCode(e)
    if (code === 2002) editErrors.superPassword = '只有超级管理员能修改参数，请确认密码'
    else if (code === 1001) editErrors.value = '超出取值范围'
    else showApiError(e, '修改失败')
  } finally {
    editSaving.value = false
  }
}

// ================= ② 审计日志 =================
const logFilters = reactive({ range: null as [string, string] | null, operatorId: '' as number | '', action: '', targetType: '', targetId: '' })
const more = ref(false)
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const logs = ref<AuditLog[]>([])
const detailVisible = ref(false)
const current = ref<AuditLog | null>(null)

function rangeParams(): { startTime?: string; endTime?: string } {
  if (!logFilters.range || !logFilters.range[0] || !logFilters.range[1]) return {}
  return { startTime: logFilters.range[0], endTime: logFilters.range[1] }
}

async function loadLogs(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchAuditLogs({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      ...rangeParams(),
      operatorId: logFilters.operatorId,
      action: logFilters.action.trim(),
      targetType: logFilters.targetType.trim(),
      targetId: logFilters.targetId.trim(),
    })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await loadLogs(); return }
    logs.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '审计日志加载失败')
  } finally {
    loading.value = false
  }
}

function searchLogs(): void {
  toFirstPage()
  loadLogs()
}

function resetLogFilters(): void {
  Object.assign(logFilters, { range: null, operatorId: '', action: '', targetType: '', targetId: '' })
  searchLogs()
}

function openDetail(row: AuditLog): void {
  current.value = row
  detailVisible.value = true
}

/** 变更前后 JSON 格式化显示（敏感字段后端已脱敏） */
function prettyJson(v: unknown): string {
  if (v === null || v === undefined || v === '') return '—'
  if (typeof v === 'string') {
    try {
      return JSON.stringify(JSON.parse(v), null, 2)
    } catch {
      return v
    }
  }
  try {
    return JSON.stringify(v, null, 2)
  } catch {
    return String(v)
  }
}

function onTabChange(tab: string | number | string[] | undefined): void {
  if (String(tab) === 'logs' && !loaded.value) loadLogs()
}

onMounted(loadParams)

defineExpose({ loadParams, loadLogs, openEdit, submitEdit, openDetail, editForm, editErrors, activeTab, prettyJson })
</script>

<template>
  <div class="page">
    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <!-- ============ 参数 ============ -->
      <el-tab-pane label="全局参数" name="params">
        <div class="page">
          <div class="toolbar">
            <el-form inline class="toolbar-filters" @submit.prevent>
              <el-form-item label="搜索">
                <el-input v-model="keyword" placeholder="参数键或名称" clearable style="width: 260px" />
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button :loading="paramsLoading" @click="loadParams">刷新</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="filteredParams" v-loading="paramsLoading" empty-text="没有符合条件的参数">
              <el-table-column label="参数" min-width="210" show-overflow-tooltip>
                <template #default="{ row }"><span class="num">{{ row.paramKey }}</span></template>
              </el-table-column>
              <el-table-column prop="paramName" label="名称" width="130" show-overflow-tooltip />
              <el-table-column label="当前值" width="130" show-overflow-tooltip>
                <template #default="{ row }"><span class="num">{{ row.paramValue }}</span></template>
              </el-table-column>
              <el-table-column prop="description" label="说明" min-width="240" show-overflow-tooltip />
              <el-table-column label="取值范围" width="110">
                <template #default="{ row }"><span class="num nowrap">{{ rangeText(row) }}</span></template>
              </el-table-column>
              <el-table-column label="修改人" width="90">
                <template #default="{ row }">{{ row.updateByName || '—' }}</template>
              </el-table-column>
              <el-table-column label="修改时间" width="150">
                <template #default="{ row }"><span class="num nowrap">{{ formatDateTime(row.updateTime) || '—' }}</span></template>
              </el-table-column>
              <el-table-column v-if="canEdit" label="操作" width="80" fixed="right">
                <template #default="{ row }"><el-button link type="primary" @click="openEdit(row)">编辑</el-button></template>
              </el-table-column>
            </el-table>
          </section>
        </div>
      </el-tab-pane>

      <!-- ============ 审计日志 ============ -->
      <el-tab-pane label="审计日志" name="logs">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="logFilters" class="toolbar-filters" @submit.prevent="searchLogs">
              <el-form-item label="时间">
                <el-date-picker v-model="logFilters.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" range-separator="至" start-placeholder="开始时间" end-placeholder="结束时间" style="width: 340px" />
              </el-form-item>
              <el-form-item label="操作人"><el-input v-model="logFilters.operatorId" placeholder="ID" style="width: 110px" @keyup.enter="searchLogs" /></el-form-item>
              <template v-if="more">
                <el-form-item label="动作"><el-input v-model="logFilters.action" placeholder="如 freeze_card" style="width: 160px" @keyup.enter="searchLogs" /></el-form-item>
                <el-form-item label="对象类型"><el-input v-model="logFilters.targetType" placeholder="如 card" style="width: 130px" @keyup.enter="searchLogs" /></el-form-item>
                <el-form-item label="对象 ID"><el-input v-model="logFilters.targetId" style="width: 120px" @keyup.enter="searchLogs" /></el-form-item>
              </template>
              <el-form-item>
                <el-button link type="primary" @click="more = !more">{{ more ? '收起' : '更多筛选' }}</el-button>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button @click="resetLogFilters">重置</el-button>
              <el-button type="primary" @click="searchLogs">查询</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="logs" v-loading="loading" empty-text="没有符合条件的日志">
              <el-table-column label="时间" width="160">
                <template #default="{ row }"><span class="num">{{ row.createTime }}</span></template>
              </el-table-column>
              <el-table-column prop="operatorName" label="操作人" width="120" />
              <el-table-column label="动作" min-width="150">
                <template #default="{ row }">{{ row.actionName || row.action || '—' }}</template>
              </el-table-column>
              <el-table-column label="对象" min-width="160">
                <template #default="{ row }">
                  <span>{{ row.targetType || '—' }}</span>
                  <span v-if="row.targetId !== null && row.targetId !== undefined && row.targetId !== ''" class="num muted"> #{{ row.targetId }}</span>
                </template>
              </el-table-column>
              <el-table-column label="IP" width="130">
                <template #default="{ row }"><span class="num">{{ row.ip || '—' }}</span></template>
              </el-table-column>
              <el-table-column prop="summary" label="摘要" min-width="240" show-overflow-tooltip />
              <el-table-column label="操作" width="80" fixed="right">
                <template #default="{ row }"><el-button link type="primary" @click="openDetail(row)">详情</el-button></template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadLogs" />
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 编辑参数 -->
    <el-dialog v-model="editVisible" title="修改参数" width="520px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="参数"><span class="num">{{ editForm.paramKey }}</span></el-form-item>
        <el-form-item label="名称">{{ editForm.paramName }}</el-form-item>
        <el-form-item v-if="editForm.description" label="说明"><span class="muted">{{ editForm.description }}</span></el-form-item>
        <el-form-item label="取值范围"><span class="num">{{ rangeText(editForm as unknown as SysParam) }}</span></el-form-item>
        <el-form-item label="新值" required :error="editErrors.value">
          <el-input v-model="editForm.value" style="width: 240px" />
        </el-form-item>
        <el-form-item label="超管密码" required :error="editErrors.superPassword">
          <el-input v-model="editForm.superPassword" type="password" show-password style="width: 240px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSaving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 日志详情 -->
    <el-drawer v-model="detailVisible" title="审计日志" size="560px">
      <template v-if="current">
        <el-descriptions :column="1" size="small">
          <el-descriptions-item label="时间"><span class="num">{{ current.createTime }}</span></el-descriptions-item>
          <el-descriptions-item label="操作人">{{ current.operatorName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="操作人 ID"><span class="num">{{ current.operatorId || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="动作">{{ current.actionName || current.action || '—' }}</el-descriptions-item>
          <el-descriptions-item label="对象"><span class="num">{{ current.targetType || '—' }} #{{ current.targetId ?? '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="IP"><span class="num">{{ current.ip || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="摘要">{{ current.summary || '—' }}</el-descriptions-item>
        </el-descriptions>
        <h4 class="section-title">变更前</h4>
        <pre class="json on-ink">{{ prettyJson(current.before) }}</pre>
        <h4 class="section-title">变更后</h4>
        <pre class="json on-ink">{{ prettyJson(current.after) }}</pre>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.section-title {
  margin: 18px 0 6px;
  font-size: 15px;
  font-weight: 600;
  color: var(--yq-text);
}
.json {
  margin: 0;
  padding: 12px;
  background: var(--yq-code-bg);
  color: var(--yq-on-ink);
  border-radius: 4px;
  font-family: var(--yq-num-font);
  font-size: var(--fs-small);
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
