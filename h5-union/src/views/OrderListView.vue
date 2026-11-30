<script setup lang="ts">
// G0a 团购单列表（文档 4.3 G0a）：#39 分页 20、触底加载；单位信息；操作按状态（orderActions），每张单一个主动作
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import OrderCard from '../components/OrderCard.vue'
import { fetchOrders, type ChannelOrder } from '../api/order'
import { exportStatement } from '../api/codes'
import { channelInfo, unitNameOf } from '../utils/session'
import { statementExportFilename } from '../utils/download'
import { apiErrorMessage } from '../utils/errors'
import { confirmDialog, loading, hideLoading, toast } from '../utils/feedback'

const router = useRouter()
const PAGE_SIZE = 20

const info = channelInfo()
const data = ref<Awaited<ReturnType<typeof fetchOrders>> | null>(null)
const unitName = computed(() => unitNameOf({ channelName: data.value?.channelName, unitName: data.value?.unitName }) || unitNameOf(info) || '本单位')
const contactText = computed(() => {
  const d = data.value
  const name = d?.contactName || info.contactName || ''
  const mobile = d?.contactMobileMask || info.contactMobileMask || ''
  return [name, mobile].filter(Boolean).join(' ')
})

const orders = ref<ChannelOrder[]>([])
const total = ref(0)
const pageNo = ref(0)
const loadingList = ref(false)
const finished = ref(false)
const error = ref('')
const exporting = ref<number | null>(null)

async function onLoad(): Promise<void> {
  if (loadingList.value || finished.value) return
  loadingList.value = true
  error.value = ''
  try {
    const next = pageNo.value + 1
    const page = await fetchOrders({ pageNo: next, pageSize: PAGE_SIZE })
    pageNo.value = next
    if (page?.channelName || page?.unitName || page?.contactName) data.value = page
    const list = page?.list ?? []
    orders.value = [...orders.value, ...list]
    total.value = page?.total ?? orders.value.length
    // 没有更多：本页不足 20 条或已到 total
    finished.value = list.length < PAGE_SIZE || orders.value.length >= total.value
  } catch (e) {
    error.value = apiErrorMessage(e, '团购单加载失败')
    finished.value = true
    toast(error.value)
  } finally {
    loadingList.value = false
  }
}

async function refresh(): Promise<void> {
  orders.value = []
  pageNo.value = 0
  finished.value = false
  await onLoad()
}

function retry(): void {
  error.value = ''
  refresh()
}

function goNew(): void {
  router.push('/orders/new')
}

async function onAction(key: string, order: ChannelOrder): Promise<void> {
  if (key === 'statement') {
    if (exporting.value !== null) return
    const ok = await confirmDialog('下载对账单', '对账单是 Excel 文件，只含卡号后 4 位和脱敏姓名。', '下载')
    if (!ok) return
    exporting.value = order.id
    loading('正在生成文件…')
    try {
      await exportStatement(order.id, statementExportFilename(order.orderNo))
    } catch (e) {
      toast(apiErrorMessage(e, '导出失败'))
    } finally {
      hideLoading()
      exporting.value = null
    }
    return
  }
  const target = key === 'continue' || key === 'pay-info' || key === 'contract' ? `/orders/${order.id}/contract` : key === 'import' ? `/orders/${order.id}/import` : key === 'codes' ? `/orders/${order.id}/codes` : `/orders/${order.id}/progress`
  router.push(target)
}

onMounted(onLoad)

defineExpose({ onLoad, refresh, onAction, orders, finished })
</script>

<template>
  <div class="page">
    <PageHeader title="我的团购单" :back="false" />

    <header class="unit">
      <div class="unit-name h2">{{ unitName }}</div>
      <div class="unit-meta">
        <span class="tag g">已建档</span>
        <span class="muted">经办人 {{ contactText || '—' }}</span>
      </div>
    </header>

    <div v-if="orders.length" class="muted list-count">共 <span class="num">{{ total }}</span> 单</div>

    <!-- 首屏骨架 -->
    <div v-if="loadingList && !orders.length" aria-busy="true">
      <div v-for="i in 2" :key="i" class="sk" />
    </div>

    <div v-else-if="error && !orders.length" class="empty card">
      <div class="empty-title">团购单加载失败</div>
      <div class="empty-text">{{ error }}</div>
      <button type="button" class="btn-ghost" @click="retry">重试</button>
    </div>

    <van-list v-else v-model:loading="loadingList" :finished="finished" finished-text="没有更多了" @load="onLoad">
      <OrderCard v-for="o in orders" :key="o.id" :order="o" @action="onAction" />
      <div v-if="finished && orders.length === 0" class="empty card">
        <div class="empty-title">还没有团购单</div>
        <div class="empty-text">新建一张，开始为职工购卡</div>
        <button type="button" class="btn-primary" @click="goNew">新建团购单</button>
      </div>
    </van-list>

    <div v-if="orders.length" class="dock">
      <button type="button" class="btn-primary" @click="goNew">新建团购单</button>
    </div>
  </div>
</template>

<style scoped>
.unit {
  padding: 8px 0 16px;
}
.unit-name {
  word-break: break-all;
}
.unit-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 16px;
  margin-top: 4px;
}
.list-count {
  margin: 0 0 8px 2px;
}
.sk {
  height: 168px;
  margin-bottom: 12px;
  border-radius: var(--r);
  background: var(--yq-fill);
}
</style>
