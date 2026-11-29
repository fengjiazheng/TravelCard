<script setup lang="ts">
// B9 结算管理：月份选择 + 生成结算单（#80）、结算预览（#79）、确认封顶核减并发出（#81）、重出单（#82）、登记付款（#83）、导出（#84）
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { confirmCap, exportStatement, fetchSettlePreview, fetchStatementItems, generateStatements, payStatement, regenerateStatement, type CapCard, type SettleItem, type StatementPreview } from '../api/settle'
import { fetchMerchants } from '../api/merchant'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import UploadField from '../components/base/UploadField.vue'
import { itemTypeText, settleActions, settleTotals, statementIdOf, statementStatusTagType, type SettleAction } from '../utils/ops'
import { formatMonth } from '../utils/date'
import { formatMoney } from '../utils/format'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { currentRole } from '../utils/roles'
import { uuid } from '../utils/uuid'

const route = useRoute()
const router = useRouter()
const role = currentRole()
const activeTab = ref<'statements' | 'cap'>('statements')

const month = ref(formatMonth())
const loading = ref(false)
const generating = ref(false)
const statements = ref<StatementPreview[]>([])
const capList = ref<CapCard[]>([])
const capTotal = ref('')
const merchantOptions = ref<Array<{ id: number; merchantName: string }>>([])

/** 结算单状态：0 待财务确认核减 ｜ 1 待景区确认 ｜ 2 景区已确认 ｜ 3 已付款 ｜ 4 有异议 */
const STATUS_NAMES: Record<number, string> = { 0: '待确认核减', 1: '待景区确认', 2: '已确认', 3: '已付款', 4: '有异议' }
const STATUS_OPTIONS = Object.entries(STATUS_NAMES).map(([v, label]) => ({ value: Number(v), label }))

const statusFilter = ref<number | ''>('')
const shownStatements = computed(() => (statusFilter.value === '' ? statements.value : statements.value.filter((s) => s.status === statusFilter.value)))
const totals = computed(() => settleTotals(shownStatements.value))

function statusText(status: number | null | undefined): string {
  return status === undefined || status === null ? '—' : (STATUS_NAMES[status] ?? String(status))
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const data = await fetchSettlePreview(month.value)
    statements.value = data?.statements ?? []
    capList.value = data?.capList ?? []
    capTotal.value = data?.capTotal ?? ''
  } catch (e) {
    showApiError(e, '结算预览加载失败')
    statements.value = []
    capList.value = []
  } finally {
    loading.value = false
  }
}

async function loadMerchants(): Promise<void> {
  try {
    const page = await fetchMerchants({ pageNo: 1, pageSize: 100 })
    merchantOptions.value = page?.list ?? []
  } catch {
    merchantOptions.value = []
  }
}

function actionsOf(row: StatementPreview): SettleAction[] {
  return settleActions(row.status, role)
}

/** 行内按钮用短名；对话框标题用全名 */
const SHORT_LABELS: Record<SettleAction, string> = {
  detail: '明细',
  export: '导出',
  cap: '确认核减并发出',
  pay: '登记付款',
  objections: '异议',
  review: '复核',
  regenerate: '重出单',
}

function idOf(row: StatementPreview): number | null {
  return statementIdOf(row)
}

// ---- 生成结算单 ----
async function onGenerate(): Promise<void> {
  if (generating.value) return
  const ok = await confirmBox(`确认生成 ${month.value} 的结算单？`, '生成结算单', { type: 'warning' })
  if (!ok) return
  generating.value = true
  try {
    const res = await generateStatements(month.value, uuid())
    success(`已生成 ${res?.generated ?? 0} 张结算单`)
    await load()
  } catch (e) {
    showApiError(e, '生成失败')
  } finally {
    generating.value = false
  }
}

// ---- 明细抽屉 ----
const detailVisible = ref(false)
const detailRow = ref<StatementPreview | null>(null)
const detailItems = ref<SettleItem[]>([])
const detailTotal = ref(0)
const detailLoading = ref(false)
const detailError = ref('')
const itemType = ref<number | ''>('')
const detailPager = usePaging(20)

async function openDetail(row: StatementPreview): Promise<void> {
  const id = idOf(row)
  if (id === null) return
  detailRow.value = row
  detailVisible.value = true
  detailPager.pageNo.value = 1
  itemType.value = ''
  await loadItems()
}

async function loadItems(): Promise<void> {
  const id = detailRow.value ? idOf(detailRow.value) : null
  if (id === null) return
  detailLoading.value = true
  detailError.value = ''
  try {
    const page = await fetchStatementItems(id, { pageNo: detailPager.pageNo.value, pageSize: detailPager.pageSize.value, itemType: itemType.value })
    detailItems.value = page?.list ?? []
    detailTotal.value = page?.total ?? 0
  } catch (e) {
    if (apiErrorCode(e) === 404) {
      detailError.value = '明细暂时拿不到，请稍后再试'
      detailItems.value = []
      detailTotal.value = 0
    } else {
      detailError.value = apiErrorMessage(e, '明细加载失败')
    }
  } finally {
    detailLoading.value = false
  }
}

function onItemTypeChange(): void {
  detailPager.pageNo.value = 1
  loadItems()
}

// ---- 确认封顶核减并发出（F/S） ----
const capVisible = ref(false)
const capSaving = ref(false)
const capForm = reactive({ id: 0, merchantName: '', merchantId: 0, countAmount: '0', suggest: '0', capDeduction: '', adjustments: [] as Array<{ cardId: number; cardNoTail: string; amount: string; reason: string }>, requestId: '' })
const capError = ref('')

/** 该景区在超封顶清单里的建议核减额（来自 capList.byMerchant） */
function suggestOf(merchantId: number): { total: number; cards: CapCard[] } {
  const cards = capList.value.filter((c) => (c.byMerchant ?? []).some((m) => merchantOptions.value.find((x) => x.merchantName === m.merchantName)?.id === merchantId))
  const total = cards.reduce((sum, c) => {
    const mine = (c.byMerchant ?? []).filter((m) => merchantOptions.value.find((x) => x.merchantName === m.merchantName)?.id === merchantId)
    return sum + mine.reduce((s, m) => s + Number(m.amount || 0), 0)
  }, 0)
  return { total, cards }
}

function openCap(row: StatementPreview): void {
  const id = idOf(row)
  if (id === null) {
    showApiError(new Error('预览接口未返回结算单 id'), '这张结算单缺少 id，暂时不能操作')
    return
  }
  const suggest = suggestOf(row.merchantId)
  capForm.id = id
  capForm.merchantId = row.merchantId
  capForm.merchantName = row.merchantName
  capForm.countAmount = row.countAmount
  capForm.suggest = suggest.total.toFixed(2)
  capForm.capDeduction = `-${suggest.total.toFixed(2)}`
  capForm.adjustments = suggest.cards.map((c) => ({
    cardId: c.cardId,
    cardNoTail: c.cardNoTail,
    amount: c.suggestDeduction,
    reason: '',
  }))
  capForm.requestId = uuid()
  capError.value = ''
  capVisible.value = true
}

function validateCap(): boolean {
  capError.value = ''
  const n = Number(capForm.capDeduction)
  if (!capForm.capDeduction || Number.isNaN(n)) {
    capError.value = '请填写核减金额'
    return false
  }
  if (n > 0) {
    capError.value = '核减金额须为负数或 0'
    return false
  }
  if (Math.abs(n) > Number(capForm.countAmount) + 1e-9) {
    capError.value = '核减金额不能超出按次金额'
    return false
  }
  return true
}

async function submitCap(): Promise<void> {
  if (capSaving.value) return
  if (!validateCap()) return
  const ok = await confirmBox(`确认 ${capForm.merchantName} 核减 ${formatMoney(capForm.capDeduction)} 并发出结算单？发出后会通知景区确认。`, '确认封顶核减并发出', { type: 'warning' })
  if (!ok) return
  capSaving.value = true
  try {
    const adjustments = capForm.adjustments
      .filter((a) => a.reason.trim())
      .map((a) => ({ cardId: a.cardId, amount: Number(a.amount).toFixed(2), reason: a.reason.trim() }))
    await confirmCap(capForm.id, { capDeduction: Number(capForm.capDeduction).toFixed(2), adjustments: adjustments.length ? adjustments : undefined, requestId: capForm.requestId })
    success('核减已确认，结算单已发出')
    capVisible.value = false
    await load()
  } catch (e) {
    if (apiErrorCode(e) === 7003) showApiError(e, '核减金额无效：须为负数，且不能超出按次金额')
    else showApiError(e, '操作失败')
  } finally {
    capSaving.value = false
  }
}

// ---- 红字冲减重出单（O/S） ----
async function onRegenerate(row: StatementPreview): Promise<void> {
  const id = idOf(row)
  if (id === null) return
  const ok = await confirmBox(`对 ${row.merchantName} 重出结算单？重出后景区需要重新确认。`, '红字冲减重出单', { type: 'warning' })
  if (!ok) return
  try {
    const res = await regenerateStatement(id, uuid())
    success(`已重出结算单，景区须在 ${res?.confirmDeadline ?? '截止日前'} 前确认`)
    await load()
  } catch (e) {
    if (apiErrorCode(e) === 7002) showApiError(e, '只有「有异议」的结算单能重出单')
    else showApiError(e, '重出单失败')
  }
}

// ---- 查看异议记录 ----
const objectionVisible = ref(false)
function openObjections(row: StatementPreview): void {
  detailRow.value = row
  objectionVisible.value = true
}

function goReview(row: StatementPreview): void {
  const id = idOf(row)
  router.push({ path: '/verify-records', query: id === null ? {} : { statementId: String(id) } })
}

// ---- 登记付款（F/S） ----
const payVisible = ref(false)
const paySaving = ref(false)
const payForm = reactive({ id: 0, merchantName: '', payableAmount: '', payTime: '', voucherUrl: '' })
const payErrors = reactive({ payTime: '' })

function openPay(row: StatementPreview): Promise<void> {
  const id = idOf(row)
  if (id === null) return Promise.resolve()
  Object.assign(payForm, { id, merchantName: row.merchantName, payableAmount: row.payableAmount, payTime: nowDateTime(), voucherUrl: '' })
  payErrors.payTime = ''
  payVisible.value = true
  return Promise.resolve()
}

function nowDateTime(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

async function submitPay(): Promise<void> {
  if (paySaving.value) return
  payErrors.payTime = ''
  if (!payForm.payTime) {
    payErrors.payTime = '请选择付款时间'
    return
  }
  const ok = await confirmBox(`确认已向 ${payForm.merchantName} 付款 ${formatMoney(payForm.payableAmount)}？登记后状态变为已付款。`, '登记付款', { type: 'warning' })
  if (!ok) return
  paySaving.value = true
  try {
    await payStatement(payForm.id, { payTime: payForm.payTime, voucherUrl: payForm.voucherUrl || undefined })
    success('付款已登记')
    payVisible.value = false
    await load()
  } catch (e) {
    if (apiErrorCode(e) === 7002) showApiError(e, '只有「已确认」的结算单能登记付款')
    else showApiError(e, '登记失败')
  } finally {
    paySaving.value = false
  }
}

// ---- 导出 ----
const exporting = ref<number | null>(null)
async function onExport(row: StatementPreview): Promise<void> {
  const id = idOf(row)
  if (id === null) return
  exporting.value = id
  try {
    await exportStatement(id, statementFilename(row))
  } catch (e) {
    showApiError(e, '导出失败')
  } finally {
    exporting.value = null
  }
}

/** 文件名（附录 D.5）：结算明细_{景区}_{月份}.xlsx */
function statementFilename(row: StatementPreview): string {
  const safe = (s: string) => s.replace(/[\\/:*?"<>|\s]+/g, '_')
  return `结算明细_${safe(row.merchantName)}_${month.value}.xlsx`
}

/** 超封顶清单的「分景区明细」：娘子关 ¥25.00；藏山景区 ¥16.70 */
function byMerchantText(row: CapCard): string {
  const list = row.byMerchant ?? []
  if (!list.length) return '—'
  return list.map((m) => `${m.merchantName} ${formatMoney(m.amount)}`).join('；')
}

async function exportAll(): Promise<void> {
  for (const row of shownStatements.value) await onExport(row)
}

/** el-table 合计行 */
function summaryRow(): string[] {
  return [
    '合计',
    String(totals.value.verifyCount || ''),
    totals.value.unitPrices.map((p) => formatMoney(p)).join(' / '),
    formatMoney(totals.value.countAmount),
    formatMoney(totals.value.adjustAmount),
    formatMoney(totals.value.capDeduction),
    formatMoney(totals.value.payableAmount),
    '',
    '',
    '',
  ]
}

onMounted(async () => {
  // 工作台待办：/settle?status=0&month=YYYY-MM（待确认核减）/ status=4（有异议）
  if (typeof route.query.month === 'string' && /^\d{4}-\d{2}$/.test(route.query.month)) month.value = route.query.month
  if (typeof route.query.status === 'string' && route.query.status in STATUS_NAMES) statusFilter.value = Number(route.query.status)
  await Promise.all([load(), loadMerchants()])
})

defineExpose({ load, onGenerate, actionsOf, openDetail, loadItems, openCap, submitCap, capForm, onRegenerate, openPay, submitPay, payForm, onExport, month, activeTab, statements, statusFilter })
</script>

<template>
  <div class="page">
    <div class="toolbar">
      <el-form inline class="toolbar-filters" @submit.prevent>
        <el-form-item label="月份">
          <el-date-picker v-model="month" type="month" value-format="YYYY-MM" format="YYYY-MM" placeholder="选择月份" style="width: 130px" @change="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" clearable placeholder="全部" style="width: 140px">
            <el-option v-for="o in STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <div class="toolbar-actions">
        <el-button :disabled="shownStatements.length === 0" @click="exportAll">导出全部明细</el-button>
        <el-button type="primary" :loading="generating" @click="onGenerate">生成结算单</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab">
      <!-- ============ 结算单列表 ============ -->
      <el-tab-pane label="结算单" name="statements">
        <section class="panel">
          <el-table :data="shownStatements" v-loading="loading" empty-text="这个月还没有结算单" show-summary :summary-method="summaryRow">
            <el-table-column prop="merchantName" label="景区" min-width="120" />
            <el-table-column label="有效核销" width="90" align="right">
              <template #default="{ row }"><span class="num">{{ row.verifyCount ?? '—' }}</span></template>
            </el-table-column>
            <el-table-column label="单价" width="80" align="right">
              <template #default="{ row }"><span class="num">{{ row.unitPrice ? formatMoney(row.unitPrice) : '—' }}</span></template>
            </el-table-column>
            <el-table-column label="按次金额" width="100" align="right">
              <template #default="{ row }"><span class="num">{{ formatMoney(row.countAmount) }}</span></template>
            </el-table-column>
            <el-table-column label="红字冲减" width="90" align="right">
              <template #default="{ row }"><span class="num">{{ row.adjustAmount && Number(row.adjustAmount) !== 0 ? formatMoney(row.adjustAmount) : '—' }}</span></template>
            </el-table-column>
            <el-table-column label="封顶核减" width="90" align="right">
              <template #default="{ row }"><span class="num">{{ row.capDeduction && Number(row.capDeduction) !== 0 ? formatMoney(row.capDeduction) : '—' }}</span></template>
            </el-table-column>
            <el-table-column label="应结金额" width="100" align="right">
              <template #default="{ row }"><b class="num">{{ formatMoney(row.payableAmount) }}</b></template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }"><StatusTag :text="statusText(row.status)" :type="statementStatusTagType(row.status)" :variant="row.status === 0 || row.status === 4 ? 'tag' : 'dot'" /></template>
            </el-table-column>
            <el-table-column label="确认截止" width="100">
              <template #default="{ row }"><span class="num">{{ row.confirmDeadline || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="240" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-for="a in actionsOf(row)"
                  :key="a"
                  link
                  :type="a === 'regenerate' ? 'danger' : 'primary'"
                  :loading="exporting === idOf(row)"
                  :disabled="a !== 'export' && a !== 'detail' && idOf(row) === null"
                  @click="a === 'detail' ? openDetail(row) : a === 'cap' ? openCap(row) : a === 'regenerate' ? onRegenerate(row) : a === 'pay' ? openPay(row) : a === 'export' ? onExport(row) : a === 'review' ? goReview(row) : openObjections(row)"
                >
                  {{ SHORT_LABELS[a] }}
                </el-button>
                <el-tooltip v-if="idOf(row) === null" content="预览接口没有返回结算单 id，暂时不能操作"><span class="muted">缺少 id</span></el-tooltip>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </el-tab-pane>

      <!-- ============ 超封顶清单 ============ -->
      <el-tab-pane name="cap">
        <template #label>超封顶清单<span class="tab-count num">{{ capList.length }}</span></template>
        <section class="panel">
          <div class="panel-head">
            <h2 class="panel-title">超封顶清单</h2>
            <span class="stat-inline">建议核减合计 <b class="num">{{ formatMoney(capTotal) }}</b></span>
          </div>
          <el-table :data="capList" v-loading="loading" empty-text="这个月没有超封顶的卡">
            <el-table-column label="卡号" width="110">
              <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
            </el-table-column>
            <el-table-column label="持卡人" width="100">
              <template #default="{ row }">{{ row.holderMask || '—' }}</template>
            </el-table-column>
            <el-table-column label="累计核销" width="110" align="right">
              <template #default="{ row }"><span class="num">{{ row.totalCount ?? '—' }}</span> 次</template>
            </el-table-column>
            <el-table-column label="累计金额" width="110" align="right">
              <template #default="{ row }"><span class="num">{{ formatMoney(row.totalAmount) }}</span></template>
            </el-table-column>
            <el-table-column label="超出封顶" width="110" align="right">
              <template #default="{ row }"><span class="num">{{ formatMoney(row.overCap) }}</span></template>
            </el-table-column>
            <el-table-column label="建议核减" width="110" align="right">
              <template #default="{ row }"><b class="num">{{ formatMoney(row.suggestDeduction) }}</b></template>
            </el-table-column>
            <el-table-column label="分景区" min-width="240">
              <template #default="{ row }"><span class="num">{{ byMerchantText(row) }}</span></template>
            </el-table-column>
          </el-table>
        </section>
      </el-tab-pane>
    </el-tabs>

    <!-- ============ 明细抽屉 ============ -->
    <el-drawer v-model="detailVisible" :title="`${detailRow?.merchantName ?? ''} ${month} 结算明细`" size="720px">
      <div v-if="detailRow" class="detail-head">
        <StatusTag :text="statusText(detailRow.status)" :type="statementStatusTagType(detailRow.status)" />
        <span>有效核销 <b class="num">{{ detailRow.verifyCount }}</b> 次</span>
        <span>应结 <b class="num">{{ formatMoney(detailRow.payableAmount) }}</b></span>
        <el-select v-model="itemType" clearable placeholder="全部类型" style="width: 130px; margin-left: auto" @change="onItemTypeChange">
          <el-option label="核销明细" :value="1" />
          <el-option label="红字冲减" :value="2" />
          <el-option label="封顶核减" :value="3" />
        </el-select>
      </div>
      <el-alert v-if="detailError" type="warning" :closable="false" :title="detailError" show-icon style="margin-bottom: 8px" />
      <el-table :data="detailItems" v-loading="detailLoading" empty-text="暂无明细">
        <el-table-column label="类型" width="100">
          <template #default="{ row }">{{ itemTypeText(row.itemType) }}</template>
        </el-table-column>
        <el-table-column label="时间" width="160">
          <template #default="{ row }"><span class="num">{{ row.verifyTime || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="卡号" width="100">
          <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
        </el-table-column>
        <el-table-column label="持卡人" width="100">
          <template #default="{ row }">{{ row.holderMask || '—' }}</template>
        </el-table-column>
        <el-table-column label="核销员" width="110">
          <template #default="{ row }">{{ row.operatorName || '后台补录' }}</template>
        </el-table-column>
        <el-table-column label="金额" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ formatMoney(row.amount) }}</span></template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="140" />
      </el-table>
      <el-pagination v-model:current-page="detailPager.pageNo.value" v-model:page-size="detailPager.pageSize.value" :total="detailTotal" layout="total, prev, pager, next" class="pager" @current-change="loadItems" />
    </el-drawer>

    <!-- ============ 异议记录 ============ -->
    <el-dialog v-model="objectionVisible" title="异议记录" width="520px">
      <el-descriptions v-if="detailRow" :column="1" size="small">
        <el-descriptions-item label="景区">{{ detailRow.merchantName }}</el-descriptions-item>
        <el-descriptions-item label="月份"><span class="num">{{ month }}</span></el-descriptions-item>
        <el-descriptions-item label="异议原因">{{ detailRow.objectionReason || '—' }}</el-descriptions-item>
        <el-descriptions-item label="异议记录"><span class="num">{{ (detailRow.objectionRecordIds ?? []).join('、') || '—' }}</span></el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="objectionVisible = false">关闭</el-button>
        <el-button v-if="detailRow" type="primary" @click="goReview(detailRow); objectionVisible = false">去核销记录复核</el-button>
      </template>
    </el-dialog>

    <!-- ============ 确认封顶核减 ============ -->
    <el-dialog v-model="capVisible" title="确认封顶核减并发出" width="640px" destroy-on-close>
      <el-form label-width="120px" @submit.prevent>
        <el-form-item label="景区">{{ capForm.merchantName }}</el-form-item>
        <el-form-item label="按次金额"><span class="num">{{ formatMoney(capForm.countAmount) }}</span></el-form-item>
        <el-form-item label="建议核减"><span class="num">{{ formatMoney(capForm.suggest) }}</span></el-form-item>
        <el-form-item label="核减金额" required :error="capError">
          <el-input v-model="capForm.capDeduction" style="width: 200px"><template #append>元</template></el-input>
        </el-form-item>
        <el-form-item label="单卡调整">
          <el-table :data="capForm.adjustments" empty-text="这个景区在超封顶清单里没有记录" style="width: 100%">
            <el-table-column label="卡号" width="100">
              <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
            </el-table-column>
            <el-table-column label="建议核减" width="110" align="right">
              <template #default="{ row }"><span class="num">{{ formatMoney(row.amount) }}</span></template>
            </el-table-column>
            <el-table-column label="调整原因" min-width="220">
              <template #default="{ row }"><el-input v-model="row.reason" maxlength="100" placeholder="填了才调整这张卡，如：重复扫码" /></template>
            </el-table-column>
          </el-table>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="capVisible = false">取消</el-button>
        <el-button type="primary" :loading="capSaving" @click="submitCap">确认并发出</el-button>
      </template>
    </el-dialog>

    <!-- ============ 登记付款 ============ -->
    <el-dialog v-model="payVisible" title="登记付款" width="480px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="景区">{{ payForm.merchantName }}</el-form-item>
        <el-form-item label="应结金额"><b class="num">{{ formatMoney(payForm.payableAmount) }}</b></el-form-item>
        <el-form-item label="付款时间" required :error="payErrors.payTime">
          <el-date-picker v-model="payForm.payTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择付款时间" style="width: 100%" />
        </el-form-item>
        <el-form-item label="回单">
          <UploadField v-model="payForm.voucherUrl" biz-type="voucher" hint="图片或 PDF，可不传" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="paySaving" @click="submitPay">登记</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.detail-head {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 10px;
}
.detail-head .num {
  font-size: 15px;
}
.tab-count {
  margin-left: 6px;
  font-size: var(--fs-small);
  color: var(--yq-text-3);
}
</style>
