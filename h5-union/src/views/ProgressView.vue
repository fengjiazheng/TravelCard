<script setup lang="ts">
// G5 进度与对账（文档 4.3 G5）：#45 指标 + 激活率进度条 + #49 下载对账单（带「内部」水印）
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import { fetchOrder, fetchProgress, type OrderProgress } from '../api/order'
import { exportStatement } from '../api/codes'
import { statementExportFilename } from '../utils/download'
import { formatRate, ratePercent } from '../utils/status'
import { apiErrorMessage } from '../utils/errors'
import { confirmDialog, loading, hideLoading, toast } from '../utils/feedback'

const route = useRoute()
const orderId = computed(() => Number(route.params.id))

const progress = ref<OrderProgress | null>(null)
const orderNo = ref('')
const exporting = ref(false)

const rateText = computed(() => formatRate(progress.value?.activationRate))
const ratePct = computed(() => ratePercent(progress.value?.activationRate))
const unactivated = computed(() => progress.value?.unactivatedCount ?? Math.max(0, (progress.value?.cardQty ?? 0) - (progress.value?.activatedCount ?? 0)))

async function load(): Promise<void> {
  try {
    progress.value = await fetchProgress(orderId.value)
  } catch (e) {
    toast(apiErrorMessage(e, '进度加载失败'))
  }
  try {
    const o = await fetchOrder(orderId.value)
    orderNo.value = o.orderNo ?? ''
  } catch {
    orderNo.value = ''
  }
}

async function onExport(): Promise<void> {
  if (exporting.value) return
  const ok = await confirmDialog('下载对账单', '对账单只含卡号后 4 位与脱敏姓名，不含完整身份证号与手机号，文件带「内部」水印。', '下载')
  if (!ok) return
  exporting.value = true
  loading('正在生成文件…')
  try {
    await exportStatement(orderId.value, statementExportFilename(orderNo.value))
  } catch (e) {
    toast(apiErrorMessage(e, '导出失败'))
  } finally {
    hideLoading()
    exporting.value = false
  }
}

onMounted(load)

defineExpose({ load, onExport, progress, orderNo })
</script>

<template>
  <div class="page">
    <PageHeader title="进度与对账" />
    <StepBar :current="4" />

    <div class="kpi">
      <div><b>{{ progress?.cardQty?.toLocaleString() ?? '—' }}</b><small>采购卡量</small></div>
      <div><b>{{ progress?.activatedCount?.toLocaleString() ?? '—' }}</b><small>已激活</small></div>
      <div><b>{{ unactivated.toLocaleString() }}</b><small>未激活</small></div>
      <div><b>{{ progress?.verifyCount?.toLocaleString() ?? '—' }}</b><small>已核销（人次）</small></div>
    </div>

    <div class="card" style="margin-top: 10px">
      <div class="ttl">激活进度</div>
      <van-progress :percentage="ratePct" stroke-width="10" color="#1565c0" :show-pivot="false" />
      <div class="muted" style="margin-top: 6px">{{ rateText }}｜未激活兑换码可协商转为次年卡</div>
    </div>

    <button class="btn-ghost" :disabled="exporting" @click="onExport">下载对账单</button>
    <div class="note">对账单仅含卡号后 4 位与脱敏姓名，不含完整身份证号；导出文件带「内部」水印。</div>
  </div>
</template>
