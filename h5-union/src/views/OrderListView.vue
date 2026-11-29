<script setup lang="ts">
// G0a 团购单列表（文档 4.3 G0a）：#39 分页 20、触底加载；单位卡片；操作按状态（orderActions）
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
  return [name, mobile].filter(Boolean).join(' · ')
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

function goNew(): void {
  router.push('/orders/new')
}

async function onAction(key: string, order: ChannelOrder): Promise<void> {
  if (key === 'statement') {
    if (exporting.value !== null) return
    const ok = await confirmDialog('下载对账单', '对账单只含卡号后 4 位与脱敏姓名，不含完整身份证号与手机号，文件带「内部」水印。', '下载')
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
    <div class="card unit">
      <div class="avatar">{{ unitName.slice(0, 1) }}</div>
      <div class="unit-main">
        <div class="unit-name">{{ unitName }}</div>
        <div class="muted">经办人 {{ contactText || '—' }}</div>
      </div>
      <span class="tag g">已建档</span>
    </div>

    <div class="sec"><b>本单位团购单</b><span class="muted">共 {{ total }} 单</span></div>

    <van-list v-model:loading="loadingList" :finished="finished" finished-text="没有更多了" @load="onLoad">
      <OrderCard v-for="o in orders" :key="o.id" :order="o" @action="onAction" />
      <div v-if="finished && orders.length === 0" class="empty">
        暂无数据
        <div style="margin-top: 12px"><button class="btn-sm ghost" @click="goNew">去新建团购单</button></div>
      </div>
    </van-list>

    <div class="dock">
      <button class="btn-primary btn-big" @click="goNew">新建团购单</button>
    </div>
  </div>
</template>

<style scoped>
.unit {
  display: flex;
  align-items: center;
  gap: 10px;
}
.unit-main {
  flex: 1;
  min-width: 0;
}
.unit-name {
  font-size: 17px;
  font-weight: 800;
}
.sec {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 15px;
  margin: 4px 2px 8px;
}
</style>
