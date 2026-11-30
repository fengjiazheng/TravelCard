<script setup lang="ts">
// B8 核销记录：#76 筛选 / 列表、#77 逐笔复核（标记不计费 / 恢复计费）、#78 后台补录（二次确认）
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { fetchMerchants, type Merchant } from '../api/merchant'
import { fetchVerifyAccounts } from '../api/verifyAccount'
import { fetchVerifyRecords, reviewVerifyRecord, supplementVerifyRecord, type VerifyRecordRow } from '../api/verifyRecord'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { RECORD_STATUS_OPTIONS, SETTLE_EXCLUDE_OPTIONS, VERIFY_TYPE_OPTIONS, defaultRecordRange, isSupplementTimeValid, recordStatusText, settleExcludeText, supplementTimeRange, verifyTypeText } from '../utils/ops'
import { formatDateTime, formatMoney } from '../utils/format'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { hasRole } from '../utils/roles'
import { uuid } from '../utils/uuid'

const route = useRoute()
const canOps = computed(() => hasRole('OPERATOR'))

const defaultRange = defaultRecordRange()
const filters = reactive({
  range: [defaultRange.start, defaultRange.end] as [string, string] | null,
  merchantId: '' as number | '',
  cardNoTail: '',
  verifyType: '' as number | '',
  status: '' as number | '',
  settleExclude: '' as number | '',
  accountId: '' as number | '',
  statementId: '' as number | '',
})
const more = ref(false)
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const rows = ref<VerifyRecordRow[]>([])
const merchantOptions = ref<Merchant[]>([])
const accountOptions = ref<Array<{ id: number; account: string; realName: string }>>([])

function rangeParams(): { startTime?: string; endTime?: string } {
  if (!filters.range || !filters.range[0] || !filters.range[1]) return {}
  return { startTime: filters.range[0], endTime: filters.range[1] }
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchVerifyRecords({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      merchantId: filters.merchantId,
      cardNoTail: filters.cardNoTail.trim(),
      verifyType: filters.verifyType,
      status: filters.status,
      settleExclude: filters.settleExclude,
      accountId: filters.accountId,
      statementId: filters.statementId,
      ...rangeParams(),
    })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await load(); return }
    rows.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '核销记录加载失败')
  } finally {
    loading.value = false
  }
}

function search(): void {
  toFirstPage()
  load()
}

function resetFilters(): void {
  const r = defaultRecordRange()
  Object.assign(filters, { range: [r.start, r.end] as [string, string], merchantId: '', cardNoTail: '', verifyType: '', status: '', settleExclude: '', accountId: '', statementId: '' })
  search()
}

async function loadOptions(): Promise<void> {
  try {
    const page = await fetchMerchants({ pageNo: 1, pageSize: 100 })
    merchantOptions.value = page?.list ?? []
  } catch {
    merchantOptions.value = []
  }
  try {
    const page = await fetchVerifyAccounts({ pageNo: 1, pageSize: 100 })
    accountOptions.value = page?.list ?? []
  } catch {
    accountOptions.value = []
  }
}

// ---- 详情抽屉 ----
const detailVisible = ref(false)
const current = ref<VerifyRecordRow | null>(null)
function openDetail(row: VerifyRecordRow): void {
  current.value = row
  detailVisible.value = true
}

// ---- 标记不计费 / 恢复计费 ----
const reviewVisible = ref(false)
const reviewSaving = ref(false)
const reviewForm = reactive({ id: 0, cardNoTail: '', settleExclude: 1 as 0 | 1, reason: '', statementId: '' as number | '' })
const reviewErrors = reactive({ reason: '' })
const reviewError = ref('')

function openReview(row: VerifyRecordRow, settleExclude: 0 | 1): void {
  if (!canOps.value) return
  // 关联结算单：优先记录自身的 statementId，否则带当前筛选里的结算单
  const statementId = row.statementId ?? (filters.statementId === '' ? null : Number(filters.statementId))
  Object.assign(reviewForm, {
    id: row.recordId,
    cardNoTail: row.cardNoTail,
    settleExclude,
    reason: '',
    statementId: statementId ?? '',
  })
  reviewErrors.reason = ''
  reviewError.value = ''
  reviewVisible.value = true
}

async function submitReview(): Promise<void> {
  if (reviewSaving.value) return
  reviewErrors.reason = ''
  reviewError.value = ''
  if (reviewForm.settleExclude === 1 && !reviewForm.reason.trim()) {
    reviewErrors.reason = '请填写原因'
    return
  }
  reviewSaving.value = true
  try {
    await reviewVerifyRecord(reviewForm.id, {
      settleExclude: reviewForm.settleExclude,
      reason: reviewForm.settleExclude === 1 ? reviewForm.reason.trim() : undefined,
      statementId: reviewForm.statementId === '' ? null : Number(reviewForm.statementId),
    })
    success(reviewForm.settleExclude === 1 ? '已标记不计费' : '已恢复计费')
    reviewVisible.value = false
    await load()
  } catch (e) {
    reviewError.value = showApiError(e, '操作失败')
  } finally {
    reviewSaving.value = false
  }
}

// ---- 后台补录 ----
const supplementVisible = ref(false)
const supplementSaving = ref(false)
const supplementForm = reactive({ merchantId: '' as number | '', cardNo: '', verifyTime: '', reason: '', requestId: '' })
const supplementErrors = reactive({ merchantId: '', cardNo: '', verifyTime: '', reason: '' })
const window = supplementTimeRange()
const supplementLimit = computed(() => ({ min: window.start, max: window.end }))

function openSupplement(): void {
  if (!canOps.value) return
  Object.assign(supplementForm, { merchantId: filters.merchantId === '' ? '' : filters.merchantId, cardNo: '', verifyTime: window.end, reason: '', requestId: uuid() })
  clearSupplementErrors()
  supplementVisible.value = true
}

function clearSupplementErrors(): void {
  supplementErrors.merchantId = ''
  supplementErrors.cardNo = ''
  supplementErrors.verifyTime = ''
  supplementErrors.reason = ''
}

function validateSupplement(): boolean {
  clearSupplementErrors()
  if (supplementForm.merchantId === '') supplementErrors.merchantId = '请选择景区'
  const cardNo = supplementForm.cardNo.replace(/\s+/g, '').toUpperCase()
  if (!/^YQ\d{10}$/.test(cardNo)) supplementErrors.cardNo = '卡号须为 YQ 开头的 12 位'
  if (!supplementForm.verifyTime) supplementErrors.verifyTime = '请填写实际核销时间'
  else if (!isSupplementTimeValid(supplementForm.verifyTime)) supplementErrors.verifyTime = '实际核销时间须在 30 天前至昨天之间'
  if (!supplementForm.reason.trim()) supplementErrors.reason = '请填写原因'
  return !supplementErrors.merchantId && !supplementErrors.cardNo && !supplementErrors.verifyTime && !supplementErrors.reason
}

async function submitSupplement(): Promise<void> {
  if (supplementSaving.value) return
  if (!validateSupplement()) return
  const merchantName = merchantOptions.value.find((m) => m.id === supplementForm.merchantId)?.merchantName ?? supplementForm.merchantId
  const ok = await confirmBox(`确认补录？景区 ${merchantName}，卡号 …${supplementForm.cardNo.slice(-4)}，核销时间 ${supplementForm.verifyTime}，计入结算。`, '补录核销', { type: 'warning' })
  if (!ok) return
  supplementSaving.value = true
  try {
    const res = await supplementVerifyRecord({
      cardNo: supplementForm.cardNo.replace(/\s+/g, '').toUpperCase(),
      merchantId: Number(supplementForm.merchantId),
      verifyTime: supplementForm.verifyTime,
      reason: supplementForm.reason.trim(),
      requestId: supplementForm.requestId,
    })
    success(`已补录，计入 ${res?.settleMonth ?? '当月'} 结算`)
    supplementVisible.value = false
    await load()
  } catch (e) {
    // 错误码同 #27：直接展示 msg（如「该卡不含本景区权益」「今日已在本景区核销过」）
    if (apiErrorCode(e) === 1001 && /早于|晚于|时间/.test(apiErrorMessage(e))) showApiError(e, '实际核销时间须在 30 天前至昨天之间')
    else showApiError(e, '补录失败')
  } finally {
    supplementSaving.value = false
  }
}

function onSupplementCardInput(): void {
  supplementForm.cardNo = supplementForm.cardNo.replace(/\s+/g, '').toUpperCase()
}

onMounted(() => {
  // 工作台 / 结算页带 statementId 进来时预置「结算单」筛选
  if (typeof route.query.statementId === 'string' && route.query.statementId) filters.statementId = Number(route.query.statementId)
  loadOptions()
  load()
})

defineExpose({ load, openDetail, openReview, submitReview, openSupplement, submitSupplement, reviewForm, supplementForm, filters })
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-form inline :model="filters" class="toolbar-filters" @submit.prevent="search">
        <el-form-item label="时间">
          <el-date-picker v-model="filters.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" range-separator="至" start-placeholder="开始时间" end-placeholder="结束时间" style="width: 380px" />
        </el-form-item>
        <el-form-item label="景区">
          <el-select v-model="filters.merchantId" clearable filterable placeholder="全部" style="width: 150px">
            <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡号"><el-input v-model="filters.cardNoTail" placeholder="后 4 位" maxlength="4" style="width: 100px" @keyup.enter="search" /></el-form-item>
        <template v-if="more">
          <el-form-item label="方式">
            <el-select v-model="filters.verifyType" clearable placeholder="全部" style="width: 120px">
              <el-option v-for="o in VERIFY_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="filters.status" clearable placeholder="全部" style="width: 100px">
              <el-option v-for="o in RECORD_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="计入结算">
            <el-select v-model="filters.settleExclude" clearable placeholder="全部" style="width: 100px">
              <el-option v-for="o in SETTLE_EXCLUDE_OPTIONS" :key="o.value" :label="o.value === 0 ? '是' : '否'" :value="o.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="核销员">
            <el-select v-model="filters.accountId" clearable filterable placeholder="全部" style="width: 150px">
              <el-option v-for="a in accountOptions" :key="a.id" :label="`${a.realName} ${a.account}`" :value="a.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="结算单"><el-input v-model="filters.statementId" placeholder="ID" style="width: 110px" @keyup.enter="search" /></el-form-item>
        </template>
        <el-form-item>
          <el-button link type="primary" @click="more = !more">{{ more ? '收起' : '更多筛选' }}</el-button>
        </el-form-item>
      </el-form>
      <div class="toolbar-actions">
        <el-button v-if="canOps" @click="openSupplement">补录核销</el-button>
        <el-button @click="resetFilters">重置</el-button>
        <el-button type="primary" @click="search">查询</el-button>
      </div>
    </div>

    <section class="panel">
      <el-table :data="rows" v-loading="loading" empty-text="没有符合条件的核销记录">
        <el-table-column label="时间" width="150">
          <template #default="{ row }"><span class="num">{{ formatDateTime(row.verifyTime) }}</span></template>
        </el-table-column>
        <el-table-column label="卡号" width="90">
          <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
        </el-table-column>
        <el-table-column label="持卡人" width="90">
          <template #default="{ row }">{{ row.holderMask || '—' }}</template>
        </el-table-column>
        <el-table-column prop="merchantName" label="景区" min-width="120" />
        <el-table-column label="方式" width="90">
          <template #default="{ row }">{{ verifyTypeText(row.verifyType) }}</template>
        </el-table-column>
        <el-table-column label="单价" width="90" align="right">
          <template #default="{ row }"><span class="num">{{ row.settlePrice ? formatMoney(row.settlePrice) : '—' }}</span></template>
        </el-table-column>
        <el-table-column label="计入结算" width="90">
          <template #default="{ row }"><StatusTag :text="row.settleExclude === 1 ? '否' : '是'" :type="row.settleExclude === 1 ? 'danger' : 'success'" /></template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }"><StatusTag :text="recordStatusText(row.status)" :type="row.status === 1 ? 'success' : 'info'" /></template>
        </el-table-column>
        <el-table-column prop="operatorName" label="核销员" width="100" />
        <el-table-column label="结算单" width="80">
          <template #default="{ row }"><span class="num">{{ row.statementId || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <template v-if="canOps && row.status === 1">
              <el-button v-if="row.settleExclude !== 1" link type="danger" @click="openReview(row, 1)">标记不计费</el-button>
              <el-button v-else link type="primary" @click="openReview(row, 0)">恢复计费</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="load" />
    </section>

    <!-- 详情 -->
    <el-drawer v-model="detailVisible" title="核销记录" size="480px">
      <el-descriptions v-if="current" :column="1" size="small">
        <el-descriptions-item label="核销时间"><span class="num">{{ current.verifyTime }}</span></el-descriptions-item>
        <el-descriptions-item label="卡号"><span class="num">…{{ current.cardNoTail }}</span></el-descriptions-item>
        <el-descriptions-item label="持卡人">{{ current.holderMask || '—' }}</el-descriptions-item>
        <el-descriptions-item label="景区">{{ current.merchantName }}</el-descriptions-item>
        <el-descriptions-item label="方式">{{ verifyTypeText(current.verifyType) }}</el-descriptions-item>
        <el-descriptions-item label="单价"><span class="num">{{ current.settlePrice ? formatMoney(current.settlePrice) : '—' }}</span></el-descriptions-item>
        <el-descriptions-item label="计入结算">{{ settleExcludeText(current.settleExclude ?? 0) === '不计费' ? '否' : '是' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ recordStatusText(current.status) }}</el-descriptions-item>
        <el-descriptions-item label="核销员">{{ current.operatorName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="结算单"><span class="num">{{ current.statementId || '—' }}</span></el-descriptions-item>
        <el-descriptions-item v-if="current.reviewReason" label="复核原因">{{ current.reviewReason }}</el-descriptions-item>
        <el-descriptions-item v-if="current.cancelReason" label="撤销原因">{{ current.cancelReason }}</el-descriptions-item>
        <el-descriptions-item label="记录 ID"><span class="num">{{ current.recordId }}</span></el-descriptions-item>
      </el-descriptions>
    </el-drawer>

    <!-- 标记不计费 / 恢复计费 -->
    <el-dialog v-model="reviewVisible" :title="reviewForm.settleExclude === 1 ? '标记不计费' : '恢复计费'" width="480px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="卡号"><span class="num">…{{ reviewForm.cardNoTail }}</span></el-form-item>
        <el-form-item v-if="reviewForm.settleExclude === 1" label="原因" required :error="reviewErrors.reason">
          <el-input v-model="reviewForm.reason" type="textarea" :rows="3" maxlength="200" placeholder="如：现场无对应游客" />
        </el-form-item>
        <el-form-item label="结算单">
          <el-input v-model="reviewForm.statementId" placeholder="可不填" />
        </el-form-item>
      </el-form>
      <div v-if="reviewError" class="form-error" role="alert">{{ reviewError }}</div>
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button :type="reviewForm.settleExclude === 1 ? 'danger' : 'primary'" :loading="reviewSaving" @click="submitReview">{{ reviewForm.settleExclude === 1 ? '标记不计费' : '恢复计费' }}</el-button>
      </template>
    </el-dialog>

    <!-- 后台补录 -->
    <el-dialog v-model="supplementVisible" title="补录核销" width="520px" destroy-on-close>
      <el-form label-width="110px" @submit.prevent>
        <el-form-item label="景区" required :error="supplementErrors.merchantId">
          <el-select v-model="supplementForm.merchantId" filterable placeholder="请选择" style="width: 100%">
            <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡号" required :error="supplementErrors.cardNo">
          <el-input v-model="supplementForm.cardNo" maxlength="12" placeholder="YQ 开头的 12 位" style="width: 220px" @input="onSupplementCardInput" />
        </el-form-item>
        <el-form-item label="核销时间" required :error="supplementErrors.verifyTime">
          <el-date-picker v-model="supplementForm.verifyTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择时间" style="width: 240px" />
          <div class="field-note num">可选 {{ window.start.slice(0, 10) }} 至 {{ window.end.slice(0, 10) }}</div>
        </el-form-item>
        <el-form-item label="原因" required :error="supplementErrors.reason">
          <el-input v-model="supplementForm.reason" maxlength="100" placeholder="如：断网，纸质登记表 037" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="supplementVisible = false">取消</el-button>
        <el-button type="primary" :loading="supplementSaving" @click="submitSupplement">补录</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.field-note {
  font-size: var(--fs-small);
  color: var(--yq-text-3);
  line-height: 1.6;
}
</style>
