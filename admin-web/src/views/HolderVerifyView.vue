<script setup lang="ts">
// B5 实名审核 / 学生证批量审核：#66 列表、#67 单条 / 批量通过 / 驳回。队列式：左边看照片，右边「通过」「驳回」。
// 「异常实名」页签（第五轮 A）：撤回授权 / 删除申请的持卡人列表；删除申请可「办结删除」（实名信息匿名化），撤回授权只看不改。
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { batchVerifyHolders, completeHolderDeletion, fetchAbnormalHolders, fetchHoldersVerify, type AbnormalHolderRow, type HolderVerifyRow } from '../api/holder'
import { fetchPriceRules, fetchProducts } from '../api/product'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { STUDENT_REJECT_REASONS, cardStatusTagType, cardStatusText, formatCount, holderTypeText, verifyStatusText } from '../utils/trade'
import { formatDateTime } from '../utils/format'
import { confirmBox, showApiError, success } from '../utils/feedback'

const route = useRoute()

const activeTab = ref<'pending' | 'passed' | 'rejected' | 'abnormal'>('pending')
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const rows = ref<HolderVerifyRow[]>([])
const selected = ref<HolderVerifyRow[]>([])
const pendingCount = ref<number | null>(null)
const studentRemain = ref<number | null>(null)

const pendingText = computed(() => (pendingCount.value === null ? '—' : String(pendingCount.value)))
const remainText = computed(() => (studentRemain.value === null ? '—' : String(studentRemain.value)))

const TABS: Array<{ key: typeof activeTab.value; label: string }> = [
  { key: 'pending', label: '待审' },
  { key: 'passed', label: '已通过' },
  { key: 'rejected', label: '已驳回' },
  { key: 'abnormal', label: '异常实名' },
]

function verifyStatusOf(tab: string): number | '' {
  if (tab === 'pending') return 0
  if (tab === 'passed') return 1
  if (tab === 'rejected') return 2
  return ''
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchHoldersVerify({ verifyStatus: verifyStatusOf(activeTab.value), pageNo: pageNo.value, pageSize: pageSize.value })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await load(); return }
    rows.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
    if (activeTab.value === 'pending') pendingCount.value = page?.total ?? 0
    selected.value = []
  } catch (e) {
    showApiError(e, '审核列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 学生卡余量 = 学生规则 stockLimit − soldCount */
async function loadStudentRemain(): Promise<void> {
  try {
    const products = await fetchProducts({ pageNo: 1, pageSize: 100 })
    const list = products?.list ?? []
    let remain: number | null = null
    for (const p of list) {
      const rules = await fetchPriceRules(p.id)
      for (const r of rules ?? []) {
        if (r.channelType === 3 && r.stockLimit) remain = (remain ?? 0) + (r.stockLimit - (r.soldCount ?? 0))
      }
    }
    studentRemain.value = remain
  } catch {
    studentRemain.value = null
  }
}

// ---- 异常实名页签（A1 列表 / A2 办结删除） ----
/** 1 撤回授权 ｜ 2 删除申请 */
const ABNORMAL_KINDS: Array<{ value: number; label: string }> = [
  { value: 1, label: '撤回授权' },
  { value: 2, label: '删除申请' },
]
const abnormalKind = ref<number | ''>('')
const abnormalPager = usePaging()
const abnormalRows = ref<AbnormalHolderRow[]>([])

function abnormalKindText(kind: number | null | undefined): string {
  return ABNORMAL_KINDS.find((k) => k.value === kind)?.label ?? '—'
}

async function loadAbnormal(): Promise<void> {
  abnormalPager.loading.value = true
  try {
    const page = await fetchAbnormalHolders({ kind: abnormalKind.value, pageNo: abnormalPager.pageNo.value, pageSize: abnormalPager.pageSize.value })
    if (abnormalPager.retreatIfOverflowed(page?.list?.length ?? 0)) { await loadAbnormal(); return }
    abnormalRows.value = page?.list ?? []
    abnormalPager.total.value = page?.total ?? 0
    abnormalPager.loaded.value = true
  } catch (e) {
    showApiError(e, '异常实名列表加载失败')
  } finally {
    abnormalPager.loading.value = false
  }
}

function searchAbnormal(): void {
  abnormalPager.toFirstPage()
  loadAbnormal()
}

/** 只有删除申请（kind=2）能办结；撤回授权是持卡人本人的权利，运营只看不改 */
const completeVisible = ref(false)
const completing = ref(false)
const completeForm = reactive({ holderId: 0, holderName: '', remark: '' })

function openComplete(row: AbnormalHolderRow): void {
  if (row.kind !== 2) return
  Object.assign(completeForm, { holderId: row.holderId, holderName: row.realNameMask ?? '', remark: '' })
  completeVisible.value = true
}

async function submitComplete(): Promise<void> {
  if (completing.value) return
  completing.value = true
  try {
    const remark = completeForm.remark.trim()
    await completeHolderDeletion(completeForm.holderId, remark ? { remark } : {})
    success('已办结，实名信息已清除')
    completeVisible.value = false
    await loadAbnormal()
  } catch (e) {
    showApiError(e, '办结失败')
  } finally {
    completing.value = false
  }
}

function switchTab(tab: string | number | string[] | undefined): void {
  const name = String(tab) as typeof activeTab.value
  activeTab.value = name
  toFirstPage()
  if (name === 'abnormal') {
    loadAbnormal()
    return
  }
  load()
}

// ---- 单条操作 ----
const rejectVisible = ref(false)
const saving = ref(false)
const rejectForm = reactive({ holderIds: [] as number[], reason: '', remark: '' })
const rejectError = ref('')

function pass(row: HolderVerifyRow): void {
  doBatch([row.holderId], 'pass')
}

function openReject(row: HolderVerifyRow): void {
  Object.assign(rejectForm, { holderIds: [row.holderId], reason: '', remark: '' })
  rejectError.value = ''
  rejectVisible.value = true
}

function onSelectionChange(vals: HolderVerifyRow[]): void {
  selected.value = vals
}

async function batchPass(): Promise<void> {
  if (selected.value.length === 0) return
  const ok = await confirmBox(`确认通过勾选的 ${selected.value.length} 条？`, '批量通过', { type: 'warning' })
  if (!ok) return
  await doBatch(selected.value.map((r) => r.holderId), 'pass')
}

function failedText(failed: unknown): string {
  if (Array.isArray(failed)) return failed.map((f) => (typeof f === 'object' && f ? `${(f as { holderId?: number }).holderId ?? ''} ${(f as { reason?: string }).reason ?? ''}` : String(f))).join('；')
  return failed ? String(failed) : ''
}

async function doBatch(holderIds: number[], action: 'pass' | 'reject', reason?: string): Promise<void> {
  if (saving.value) return
  saving.value = true
  try {
    const res = await batchVerifyHolders({ holderIds, action, reason })
    const n = res?.success ?? holderIds.length
    const failed = res?.failed ?? []
    const failedTextValue = failedText(failed)
    success(action === 'pass' ? `已通过 ${n} 条${failed.length ? `，失败 ${failed.length} 条：${failedTextValue}` : ''}` : `已驳回 ${n} 条`)
    rejectVisible.value = false
    await load()
  } catch (e) {
    showApiError(e, '操作失败')
  } finally {
    saving.value = false
  }
}

async function submitReject(): Promise<void> {
  if (!rejectForm.reason) {
    rejectError.value = '请选择驳回原因'
    return
  }
  const reason = rejectForm.remark.trim() ? `${rejectForm.reason}：${rejectForm.remark.trim()}` : rejectForm.reason
  await doBatch(rejectForm.holderIds, 'reject', reason)
}

/** 点击放大：审计由后端在 GET #66 时完成，前端只负责预览 */
function preview(_row: HolderVerifyRow): void {}

/** 后端 verifyImgUrl 是字符串数组（可能多张）；兼容单个字符串 */
function imgListOf(row: HolderVerifyRow): string[] {
  const v = row.verifyImgUrl as unknown
  if (Array.isArray(v)) return v.filter((s): s is string => typeof s === 'string' && s !== '')
  return v ? [String(v)] : []
}

onMounted(() => {
  // 工作台待办：/holders/verify?verifyStatus=0 或 ?tab=abnormal（进页面直接加载异常实名列表）
  if (typeof route.query.verifyStatus === 'string') {
    const v = Number(route.query.verifyStatus)
    activeTab.value = v === 1 ? 'passed' : v === 2 ? 'rejected' : 'pending'
  }
  if (route.query.tab === 'abnormal') activeTab.value = 'abnormal'
  if (activeTab.value === 'abnormal') loadAbnormal()
  else load()
  loadStudentRemain()
})

defineExpose({ load, switchTab, pass, openReject, batchPass, submitReject, doBatch, onSelectionChange, imgListOf, loadAbnormal, searchAbnormal, openComplete, submitComplete, abnormalKind, abnormalRows, completeForm, completeVisible, rejectForm, activeTab })
</script>

<template>
  <div class="page">
    <div class="filter-tabs" role="tablist" aria-label="审核状态">
      <button v-for="t in TABS" :key="t.key" type="button" role="tab" class="filter-tab" :class="{ 'is-active': activeTab === t.key }" :aria-selected="activeTab === t.key" @click="switchTab(t.key)">
        {{ t.label }}
        <span v-if="t.key === 'pending'" class="num">{{ pendingText }}</span>
      </button>
    </div>

    <div v-if="activeTab === 'abnormal'" class="toolbar">
      <el-form inline class="toolbar-filters" @submit.prevent="searchAbnormal">
        <el-form-item label="类型">
          <el-select v-model="abnormalKind" clearable placeholder="全部" style="width: 140px" @change="searchAbnormal">
            <el-option v-for="k in ABNORMAL_KINDS" :key="k.value" :label="k.label" :value="k.value" />
          </el-select>
        </el-form-item>
        <span class="stat-inline">共 <b class="num">{{ formatCount(abnormalPager.total.value) }}</b> 条</span>
      </el-form>
      <div class="toolbar-actions">
        <el-button :loading="abnormalPager.loading.value" @click="loadAbnormal">刷新</el-button>
      </div>
    </div>
    <div v-else class="toolbar">
      <div class="toolbar-filters stats">
        <span class="stat-inline">待审 <b class="num">{{ pendingText }}</b></span>
        <span class="stat-inline">学生卡余量 <b class="num">{{ remainText }}</b></span>
      </div>
      <div class="toolbar-actions">
        <el-button v-if="activeTab === 'pending'" type="primary" :disabled="selected.length === 0" :loading="saving" @click="batchPass">批量通过{{ selected.length ? `（${selected.length}）` : '' }}</el-button>
      </div>
    </div>

    <section class="panel queue">
      <!-- 异常实名：撤回授权只看不改；删除申请可办结 -->
      <template v-if="activeTab === 'abnormal'">
        <el-table :data="abnormalRows" v-loading="abnormalPager.loading.value" empty-text="没有待处理的异常实名">
          <el-table-column label="持卡人" min-width="120">
            <template #default="{ row }">{{ row.realNameMask || '—' }}</template>
          </el-table-column>
          <el-table-column label="证件号" min-width="170">
            <template #default="{ row }"><span class="num">{{ row.idCardMask || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="手机号" width="130">
            <template #default="{ row }"><span class="num">{{ row.mobileMask || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="类型" width="110">
            <template #default="{ row }">
              <StatusTag :text="row.kindName || abnormalKindText(row.kind)" :type="row.kind === 2 ? 'warning' : 'info'" :variant="row.kind === 2 ? 'tag' : 'dot'" />
            </template>
          </el-table-column>
          <el-table-column label="名下的卡" min-width="220">
            <template #default="{ row }">
              <div v-if="row.cards && row.cards.length" class="holder-cards">
                <span v-for="(c, idx) in row.cards" :key="c.cardId ?? idx" class="holder-card">
                  <span class="num">…{{ c.cardNoTail || '—' }}</span>
                  <StatusTag :text="cardStatusText(c.status, undefined, c.statusName)" :type="cardStatusTagType(c.status)" />
                </span>
              </div>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="时间" width="160">
            <template #default="{ row }"><span class="num">{{ formatDateTime(row.changeTime) || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.kind === 2" link type="danger" @click="openComplete(row)">办结删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-model:current-page="abnormalPager.pageNo.value" v-model:page-size="abnormalPager.pageSize.value" :total="abnormalPager.total.value" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadAbnormal" />
      </template>

      <template v-else>
        <el-table :data="rows" v-loading="loading" :empty-text="activeTab === 'pending' ? '没有待审的学生证' : '暂无数据'" @selection-change="onSelectionChange">
          <el-table-column v-if="activeTab === 'pending'" type="selection" width="44" />
          <el-table-column label="学生证" width="96">
            <template #default="{ row }">
              <el-image v-if="imgListOf(row).length" :src="imgListOf(row)[0]" :preview-src-list="imgListOf(row)" fit="cover" class="queue-photo" preview-teleported @show="preview(row)" />
              <span v-else class="muted">未上传</span>
            </template>
          </el-table-column>
          <el-table-column label="申请人" min-width="160">
            <template #default="{ row }">
              <div class="queue-person">{{ row.holderMask || '—' }}</div>
              <div class="queue-sub">证件后 4 位 <span class="num">{{ row.idCardTail || '—' }}</span></div>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="90">
            <template #default="{ row }">{{ holderTypeText(row.holderType) }}</template>
          </el-table-column>
          <el-table-column label="提交时间" width="160">
            <template #default="{ row }"><span class="num">{{ formatDateTime(row.verifyTime) || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <StatusTag :text="verifyStatusText(row.verifyStatus ?? verifyStatusOf(activeTab))" :type="row.verifyStatus === 1 ? 'success' : row.verifyStatus === 2 ? 'danger' : 'warning'" :variant="(row.verifyStatus ?? 0) === 0 ? 'tag' : 'dot'" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170" fixed="right" align="right">
            <template #default="{ row }">
              <!-- 行内「通过 / 驳回」都是描边：一屏只留「批量通过」一个实底主按钮 -->
              <template v-if="(row.verifyStatus ?? 0) === 0 && activeTab === 'pending'">
                <el-button type="primary" plain :loading="saving" @click="pass(row)">通过</el-button>
                <el-button type="danger" plain @click="openReject(row)">驳回</el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="load" />
      </template>
    </section>

    <el-dialog v-model="rejectVisible" title="驳回" width="460px" destroy-on-close>
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="驳回原因" required :error="rejectError">
          <el-select v-model="rejectForm.reason" placeholder="请选择" style="width: 100%">
            <el-option v-for="r in STUDENT_REJECT_REASONS" :key="r" :label="r" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="rejectForm.remark" type="textarea" :rows="2" maxlength="100" placeholder="会通知用户" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="saving" @click="submitReject">驳回</el-button>
      </template>
    </el-dialog>

    <!-- 办结删除：二次确认写清后果，备注可不填 -->
    <el-dialog v-model="completeVisible" title="办结删除" width="480px" destroy-on-close>
      <p class="complete-text">办结后这位持有人的姓名、证件号、手机号会被清除，名下的卡不能核销。确认办结？</p>
      <el-form label-width="80px" @submit.prevent>
        <el-form-item label="持卡人">{{ completeForm.holderName || '—' }}</el-form-item>
        <el-form-item label="备注"><el-input v-model="completeForm.remark" type="textarea" :rows="2" maxlength="200" placeholder="可不填" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="completeVisible = false">取消</el-button>
        <el-button type="danger" :loading="completing" @click="submitComplete">确认办结</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.stats {
  display: flex;
  align-items: center;
  gap: 24px;
  min-height: 32px;
}
.holder-cards {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
}
.holder-card {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
.complete-text {
  margin: 0 0 14px;
  line-height: 1.7;
  color: var(--yq-text);
}
</style>
