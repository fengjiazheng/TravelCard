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
  const ok = await confirmDialog('导出 Excel', `导出 ${orderNo.value} 的全部兑换码（含完整码，请妥善保管），并记录导出日志。确认导出？`, '导出')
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

    <div class="card">
      <div class="ttl">兑换码信息{{ orderNo ? ` · ${orderNo}` : '' }}</div>
      <div class="row"><span class="k">生成数量</span><span class="v">{{ progress?.cardQty?.toLocaleString() ?? '—' }} 个</span></div>
      <div class="row"><span class="k">码长</span><span class="v">12 位</span></div>
      <div class="row"><span class="k">兑换截止</span><span class="v">{{ progress?.redeemExpireDate || '—' }}</span></div>
      <div class="kpi" style="margin-top: 8px">
        <div><b>{{ (summary.used ?? 0).toLocaleString() }}</b><small>已使用</small></div>
        <div><b>{{ (summary.unused ?? 0).toLocaleString() }}</b><small>未使用</small></div>
        <div><b>{{ (summary.invalid ?? 0).toLocaleString() }}</b><small>已作废</small></div>
      </div>
    </div>

    <div class="note r"><strong>兑换后 90 天内未实名，该码作废、不退款。</strong>有效期自「领取日」起算 365 天。</div>

    <div class="card">
      <van-tabs v-model:active="status" @change="onTabChange">
        <van-tab v-for="t in TABS" :key="String(t.value)" :name="t.value" :title="t.label" />
      </van-tabs>
      <div class="field-row" style="margin: 10px 0">
        <input v-model="keyword" placeholder="按掩码搜索" style="flex: 1; min-height: 44px; border: 1px solid #cfd8e0; border-radius: 6px; padding: 0 10px; font-size: 16px" @keyup.enter="onKeywordSearch" />
        <button class="btn-sm ghost" type="button" @click="onKeywordSearch">搜索</button>
      </div>
      <van-list v-model:loading="listLoading" :finished="finished" finished-text="没有更多了" @load="onLoad">
        <div v-for="(c, i) in codes" :key="c.id ?? i" class="code-row">
          <span class="code mono">{{ c.codeMask }}</span>
          <span class="tag" :class="c.status === 1 ? 'g' : c.status === 2 ? '' : 'a'">{{ redeemStatusText(c.status, c.statusName) }}</span>
          <span class="muted">{{ c.usedDate ? formatDateTime(c.usedDate) : c.invalidReason || '' }}</span>
        </div>
        <div v-if="finished && codes.length === 0" class="empty">暂无数据</div>
      </van-list>
      <div class="muted" style="margin-top: 6px">共 {{ total }} 条；页面只显示掩码（前 2 位 + **** + 后 2 位），完整码仅通过导出获得。</div>
    </div>

    <div class="dock">
      <div class="btnrow">
        <button class="btn-ghost" @click="toImport">改用名单开卡</button>
        <button class="btn-primary" :disabled="exporting" @click="onExport">导出 Excel</button>
      </div>
      <button class="btn-ghost" @click="toProgress">下一步：进度对账</button>
    </div>
  </div>
</template>

<style scoped>
.code-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 0;
  border-bottom: 1px solid #f0f3f6;
  font-size: 15px;
}
.code-row:last-child {
  border-bottom: none;
}
.code {
  font-size: 17px;
  font-weight: 800;
  letter-spacing: 1px;
  color: var(--yq-deep);
}
.mono {
  font-family: Consolas, Menlo, monospace;
}
</style>
