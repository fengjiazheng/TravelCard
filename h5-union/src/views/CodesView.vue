<script setup lang="ts">
// G4 兑换码（模式 A，文档 4.3 G4）：#45 概览 + #47 掩码列表（按状态筛选）+ #48 导出（二次确认）
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import { fetchOrder, fetchProgress, type OrderProgress } from '../api/order'
import { exportCodes, fetchCodes, type RedeemCode } from '../api/codes'
import { codesExportFilename } from '../utils/download'
import { redeemStatusText } from '../utils/status'
import { apiErrorMessage } from '../utils/errors'
import { confirmDialog, loading, hideLoading, toast } from '../utils/feedback'
import { formatDateTime } from '../utils/format'

const route = useRoute()
const router = useRouter()
const orderId = computed(() => Number(route.params.id))
const PAGE_SIZE = 20

const TABS = [
  { value: '' as number | '', label: '全部' },
  { value: 0, label: '未使用' },
  { value: 1, label: '已使用' },
  { value: 2, label: '已作废' },
]

const progress = ref<OrderProgress | null>(null)
const orderNo = ref('')
const status = ref<number | ''>('')
const codes = ref<RedeemCode[]>([])
const total = ref(0)
const pageNo = ref(0)
const listLoading = ref(false)
const finished = ref(false)
const keyword = ref('')
const exporting = ref(false)

const summary = computed(() => progress.value?.codesSummary ?? { unused: 0, used: 0, invalid: 0 })
/** 生成数量：已经生成的码总数（未使用 + 已使用 + 已作废），不是采购卡量；概览没给汇总时退回采购卡量 */
const generated = computed<number | null>(() => {
  const s = progress.value?.codesSummary
  if (s) return (s.unused ?? 0) + (s.used ?? 0) + (s.invalid ?? 0)
  return progress.value?.cardQty ?? null
})

async function loadProgress(): Promise<void> {
  try {
    progress.value = await fetchProgress(orderId.value)
  } catch (e) {
    toast(apiErrorMessage(e, '兑换码信息加载失败'))
  }
  try {
    const o = await fetchOrder(orderId.value)
    orderNo.value = o.orderNo
  } catch {
    orderNo.value = ''
  }
}

async function onLoad(): Promise<void> {
  if (listLoading.value) return
  listLoading.value = true
  try {
    const next = pageNo.value + 1
    const page = await fetchCodes(orderId.value, { status: status.value, keyword: keyword.value.trim(), pageNo: next, pageSize: PAGE_SIZE })
    pageNo.value = next
    const list = page?.list ?? []
    codes.value = [...codes.value, ...list]
    total.value = page?.total ?? codes.value.length
    finished.value = list.length < PAGE_SIZE || codes.value.length >= total.value
  } catch (e) {
    toast(apiErrorMessage(e, '兑换码列表加载失败'))
    finished.value = true
  } finally {
    listLoading.value = false
  }
}

function resetAndLoad(): void {
  codes.value = []
  pageNo.value = 0
  finished.value = false
  onLoad()
}

function onTabChange(): void {
  resetAndLoad()
}

function onKeywordSearch(): void {
  resetAndLoad()
}

async function onExport(): Promise<void> {
  if (exporting.value) return
  const ok = await confirmDialog('导出 Excel', `导出 ${orderNo.value} 的全部兑换码？文件含完整码，请妥善保管。`, '导出')
  if (!ok) return
  exporting.value = true
  loading('正在生成文件…')
  try {
    await exportCodes(orderId.value, codesExportFilename(orderNo.value))
  } catch (e) {
    // 1001（未付款确认）直接展示 msg
    toast(apiErrorMessage(e))
  } finally {
    hideLoading()
    exporting.value = false
  }
}

function toProgress(): void {
  router.push(`/orders/${orderId.value}/progress`)
}

function toImport(): void {
  toast('发放模式在团购单创建时已确定，如需改用名单开卡请联系运营')
}

onMounted(() => {
  loadProgress()
  onLoad()
})

defineExpose({ onLoad, onExport, onTabChange, codes, finished, summary })
</script>

<template>
  <div class="page">
    <PageHeader title="兑换码" />
    <StepBar :current="3" mode="模式 A" />

    <section class="card">
      <div class="order-line"><span class="num order-no">{{ orderNo }}</span></div>
      <div class="rows">
        <div class="row"><span class="k">生成数量</span><span class="v num">{{ generated !== null ? generated.toLocaleString() : '' }} 个</span></div>
        <div class="row"><span class="k">码长</span><span class="v">12 位</span></div>
        <div class="row"><span class="k">兑换截止</span><span class="v num">{{ progress?.redeemExpireDate || '' }}</span></div>
        <div class="row"><span class="k">已使用</span><span class="v num">{{ (summary.used ?? 0).toLocaleString() }} 个</span></div>
      </div>
    </section>

    <div class="stats">
      <div><b>{{ (summary.used ?? 0).toLocaleString() }}</b><small>已使用</small></div>
      <div><b>{{ (summary.unused ?? 0).toLocaleString() }}</b><small>未使用</small></div>
      <div><b>{{ (summary.invalid ?? 0).toLocaleString() }}</b><small>已作废</small></div>
    </div>

    <p class="note r">兑换后 90 天内要完成实名，逾期作废，不退款</p>

    <section class="card codes">
      <van-tabs v-model:active="status" @change="onTabChange">
        <van-tab v-for="t in TABS" :key="String(t.value)" :name="t.value" :title="t.label" />
      </van-tabs>
      <div class="search">
        <input v-model="keyword" class="search-input" placeholder="搜索兑换码" aria-label="搜索兑换码" @keyup.enter="onKeywordSearch" />
        <button type="button" class="btn-sm" @click="onKeywordSearch">搜索</button>
      </div>
      <div class="muted total">共 <span class="num">{{ total }}</span> 个</div>
      <van-list v-model:loading="listLoading" :finished="finished" finished-text="没有更多了" @load="onLoad">
        <div v-for="(c, i) in codes" :key="c.id ?? i" class="code-row">
          <span class="code">{{ c.codeMask }}</span>
          <span class="tag" :class="c.status === 1 ? 'g' : c.status === 2 ? 'r' : ''">{{ redeemStatusText(c.status, c.statusName) }}</span>
          <span class="muted code-meta">{{ c.usedDate ? formatDateTime(c.usedDate) : c.invalidReason || '' }}</span>
        </div>
        <div v-if="finished && codes.length === 0" class="empty">
          <div class="empty-title">没有兑换码</div>
          <div v-if="keyword || status !== ''" class="empty-text">换个条件试试</div>
        </div>
      </van-list>
    </section>

    <div class="dock">
      <button type="button" class="btn-primary" :disabled="exporting" @click="onExport">导出 Excel</button>
      <div class="btnrow">
        <button type="button" class="btn-ghost" @click="toImport">改用名单开卡</button>
        <button type="button" class="btn-ghost" @click="toProgress">下一步：进度与对账</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.order-line {
  margin-bottom: 4px;
}
.order-no {
  font-size: var(--fs-body);
  font-weight: 600;
  word-break: break-all;
}
.rows {
  margin: 0 -16px;
  padding: 0 16px;
}
.codes {
  padding-bottom: 8px;
}
.codes :deep(.van-tabs) {
  margin: 0 -16px;
}
.search {
  display: flex;
  gap: 8px;
  margin: 12px 0 4px;
}
.search-input {
  flex: 1;
  min-width: 0;
  min-height: 48px;
  padding: 0 12px;
  border: 1px solid var(--yq-line);
  border-radius: var(--r);
  font-family: inherit;
  font-size: var(--fs-input);
  color: var(--yq-text);
}
.search-input:focus {
  outline: 2px solid var(--yq-ink);
  outline-offset: 1px;
  border-color: var(--yq-ink);
}
.code-row {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: 2px 12px;
  align-items: center;
  min-height: 48px;
  padding: 8px 0;
  border-bottom: 1px solid var(--yq-line-2);
}
.code-row:last-child {
  border-bottom: none;
}
.code {
  font-family: var(--font-num);
  font-variant-numeric: tabular-nums;
  font-size: var(--fs-body);
  font-weight: 600;
  letter-spacing: 1px;
  color: var(--yq-text);
}
.code-meta {
  grid-column: 1 / -1;
}
.total {
  margin: 0 0 4px;
}
</style>
