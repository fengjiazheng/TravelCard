<script setup lang="ts">
// B10 工会管理：① 单位列表 / 建档 / 启停（#85~#87）② 团购单列表 / 代下单 / 收款确认 / 生成兑换码 / 名单导入 / 查看进度（#88~#92）
import { computed, onMounted, reactive, ref } from 'vue'
import { createChannel, fetchChannelOrderCodes, fetchChannelOrders, fetchChannels, generateCodes, importRoster, payConfirmChannelOrder, updateChannel, createChannelOrder, type Channel, type ChannelOrder, type ImportErrorRow, type RedeemCode } from '../api/channel'
import { fetchPriceRules, fetchProducts, type PriceRule } from '../api/product'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import UploadField from '../components/base/UploadField.vue'
import { DELIVER_MODE_OPTIONS, UNIT_TYPE_OPTIONS, channelOrderStatusTagType, channelOrderStatusText, deliverModeText, onOffText, payStatusText, redeemStatusText, unitTypeText } from '../utils/ops'
import { formatCount } from '../utils/trade'
import { formatDateTimeFull, nextMarch31 } from '../utils/date'
import { formatDateTime, formatMoney } from '../utils/format'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { uuid } from '../utils/uuid'
import { downloadEntryQrPng } from '../utils/qrcode'

const activeTab = ref<'channels' | 'orders'>('channels')

/** 团购单来源：1 工会自助下单 ｜ 2 后台代下单 */
function sourceText(v: number | null | undefined): string {
  return v === 1 ? '工会自助下单' : v === 2 ? '后台代下单' : '—'
}

// ================= ① 单位 =================
const statusFilter = ref<number | ''>('')
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const channels = ref<Channel[]>([])

async function loadChannels(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchChannels({ pageNo: pageNo.value, pageSize: pageSize.value, status: statusFilter.value })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await loadChannels(); return }
    channels.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '单位列表加载失败')
  } finally {
    loading.value = false
  }
}

function searchChannels(): void {
  toFirstPage()
  loadChannels()
}

function resetChannelFilter(): void {
  statusFilter.value = ''
  searchChannels()
}

const channelVisible = ref(false)
const channelSaving = ref(false)
const channelForm = reactive({ id: 0, channelName: '', contactName: '', contactMobile: '', unitType: 1, remark: '', status: 1 })
const channelError = ref('')

function openCreateChannel(): void {
  Object.assign(channelForm, { id: 0, channelName: '', contactName: '', contactMobile: '', unitType: 1, remark: '', status: 1 })
  channelError.value = ''
  channelVisible.value = true
}

function openEditChannel(c: Channel): void {
  Object.assign(channelForm, { id: c.id, channelName: c.channelName, contactName: c.contactName, contactMobile: '', unitType: c.unitType ?? 1, remark: c.remark ?? '', status: c.status ?? 1 })
  channelError.value = ''
  channelVisible.value = true
}

function validateChannel(): boolean {
  channelError.value = ''
  if (!channelForm.channelName.trim()) channelError.value = '请输入单位名称'
  else if (!channelForm.contactName.trim()) channelError.value = '请输入经办人姓名'
  else if (!/^1\d{10}$/.test(channelForm.contactMobile.trim()) && channelForm.id === 0) channelError.value = '请输入 11 位手机号'
  return !channelError.value
}

/** 新增成功后弹窗展示入口链接与邀请码 */
const entryVisible = ref(false)
const entry = reactive({ channelName: '', inviteCode: '', entryUrl: '' })
const entryCopied = ref(false)

async function saveChannel(): Promise<void> {
  if (channelSaving.value) return
  if (!validateChannel()) return
  channelSaving.value = true
  try {
    if (channelForm.id) {
      const ok = await confirmBox(`确认保存对「${channelForm.channelName.trim()}」的修改？`, '编辑单位', { type: 'warning' })
      if (!ok) return
      await updateChannel(channelForm.id, {
        channelName: channelForm.channelName.trim(),
        contactName: channelForm.contactName.trim(),
        contactMobile: channelForm.contactMobile.trim(),
        unitType: channelForm.unitType,
        remark: channelForm.remark,
        status: channelForm.status,
      })
      success('单位已更新')
      channelVisible.value = false
      await Promise.all([loadChannels(), loadChannelOptions()])
    } else {
      const res = await createChannel({
        channelName: channelForm.channelName.trim(),
        contactName: channelForm.contactName.trim(),
        contactMobile: channelForm.contactMobile.trim(),
        unitType: channelForm.unitType,
        remark: channelForm.remark,
      })
      success('单位已建档')
      channelVisible.value = false
      Object.assign(entry, { channelName: channelForm.channelName.trim(), inviteCode: res?.inviteCode ?? '', entryUrl: res?.entryUrl ?? '' })
      entryCopied.value = false
      entryVisible.value = true
      await Promise.all([loadChannels(), loadChannelOptions()])
    }
  } catch (e) {
    if (apiErrorCode(e) === 1001) showApiError(e, '这个手机号已经建过档')
    else showApiError(e, '保存失败')
  } finally {
    channelSaving.value = false
  }
}

/** 启停：status 0 / 1 */
async function toggleChannel(c: Channel): Promise<void> {
  const next = c.status === 1 ? 0 : 1
  const ok = await confirmBox(next === 0 ? `确认停用单位「${c.channelName}」？停用后经办人无法登录。` : `确认启用单位「${c.channelName}」？`, '单位启停', { type: 'warning' })
  if (!ok) return
  try {
    await updateChannel(c.id, {
      channelName: c.channelName,
      contactName: c.contactName,
      contactMobile: '',
      unitType: c.unitType ?? 1,
      remark: c.remark ?? '',
      status: next,
    })
    success(next === 1 ? '已启用' : '已停用')
    await Promise.all([loadChannels(), loadChannelOptions()])
  } catch (e) {
    showApiError(e, '操作失败')
  }
}

/** 复制：navigator.clipboard，失败时退回手动选择文本 */
async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text)
    return true
  } catch {
    return false
  }
}

async function copyEntry(url: string): Promise<void> {
  const ok = await copyText(url)
  entryCopied.value = ok
  success(ok ? '已复制' : '复制失败，请手动选择文本复制')
}

/** 下载入口二维码（第五轮 C，纯前端）：入口链接编成 PNG，文件名 工会入口-<单位名>.png */
async function downloadEntryQr(c: { channelName: string; entryUrl?: string }): Promise<void> {
  if (!c.entryUrl) return
  try {
    await downloadEntryQrPng(c.entryUrl, c.channelName)
    success('二维码已下载')
  } catch (e) {
    showApiError(e, '二维码生成失败')
  }
}

const channelOptions = ref<Channel[]>([])
async function loadChannelOptions(): Promise<void> {
  try {
    const page = await fetchChannels({ pageNo: 1, pageSize: 100 })
    channelOptions.value = page?.list ?? []
  } catch {
    channelOptions.value = []
  }
}

// ================= ② 团购单 =================
const orderChannel = ref<number | ''>('')
const orderPager = usePaging()
const orders = ref<ChannelOrder[]>([])
const orderError = ref('')
const productOptions = ref<Array<{ id: number; productName: string }>>([])

async function loadProducts(): Promise<void> {
  try {
    const page = await fetchProducts({ pageNo: 1, pageSize: 100 })
    productOptions.value = page?.list ?? []
  } catch {
    productOptions.value = []
  }
}

async function loadOrders(): Promise<void> {
  orderPager.loading.value = true
  orderError.value = ''
  try {
    const page = await fetchChannelOrders({ channelId: orderChannel.value, pageNo: orderPager.pageNo.value, pageSize: orderPager.pageSize.value })
    if (orderPager.retreatIfOverflowed(page?.list?.length ?? 0)) { await loadOrders(); return }
    orders.value = page?.list ?? []
    orderPager.total.value = page?.total ?? 0
    orderPager.loaded.value = true
  } catch (e) {
    if (apiErrorCode(e) === 404) {
      orderError.value = '团购单列表暂时拿不到，请稍后再试'
      orders.value = []
      orderPager.total.value = 0
    } else {
      orderError.value = apiErrorMessage(e, '团购单加载失败')
    }
  } finally {
    orderPager.loading.value = false
  }
}

function searchOrders(): void {
  orderPager.toFirstPage()
  loadOrders()
}

function resetOrderFilter(): void {
  orderChannel.value = ''
  searchOrders()
}

function switchOrders(): void {
  if (!orderPager.loaded.value) loadOrders()
}

function channelNameOf(o: ChannelOrder): string {
  return o.channelName || channelOptions.value.find((c) => c.id === o.channelId)?.channelName || '—'
}

// ---- 代下单 ----
const orderVisible = ref(false)
const orderSaving = ref(false)
const orderForm = reactive({ channelId: '' as number | '', productId: '' as number | '', cardQty: 1000, deliverMode: 1, contractFileUrl: '', remark: '', requestId: '' })
const orderErrors = reactive({ channelId: '', productId: '', cardQty: '' })
/** 阶梯价预览（#54），最终以服务端返回为准 */
const priceRules = ref<PriceRule[]>([])

const previewPrice = computed(() => {
  const rule = matchRule(priceRules.value, orderForm.cardQty)
  return rule ? rule.price : ''
})
const previewTotal = computed(() => {
  const p = Number(previewPrice.value)
  return Number.isFinite(p) && p > 0 ? (Math.round(p * orderForm.cardQty * 100) / 100).toFixed(2) : ''
})

/** 卡量落在他所在阶梯区间（channelType=1 工会）的规则；没有区间信息时按文档默认：≥1 万张取低价，不足取高价 */
function matchRule(rules: PriceRule[], qty: number): PriceRule | null {
  const union = rules.filter((r) => r.channelType === 1 && (r.status ?? 1) === 1)
  const withRange = union.filter((r) => r.minQty !== undefined && r.minQty !== null && r.maxQty !== undefined && r.maxQty !== null)
  if (withRange.length) {
    const hit = withRange.find((r) => qty >= (r.minQty as number) && qty <= (r.maxQty as number))
    if (hit) return hit
  }
  const sorted = [...union].sort((a, b) => Number(a.price) - Number(b.price))
  return qty >= 10000 ? sorted[0] ?? null : sorted[sorted.length - 1] ?? null
}

async function openCreateOrder(): Promise<void> {
  Object.assign(orderForm, {
    channelId: orderChannel.value === '' ? (channelOptions.value[0]?.id ?? '') : orderChannel.value,
    productId: productOptions.value[0]?.id ?? '',
    cardQty: 1000,
    deliverMode: 1,
    contractFileUrl: '',
    remark: '',
    requestId: uuid(),
  })
  orderErrors.channelId = ''
  orderErrors.productId = ''
  orderErrors.cardQty = ''
  await loadPriceRules()
  orderVisible.value = true
}

async function loadPriceRules(): Promise<void> {
  if (orderForm.productId === '') {
    priceRules.value = []
    return
  }
  try {
    priceRules.value = (await fetchPriceRules(orderForm.productId)) ?? []
  } catch {
    priceRules.value = []
  }
}

function validateOrder(): boolean {
  orderErrors.channelId = orderForm.channelId === '' ? '请选择单位' : ''
  orderErrors.productId = orderForm.productId === '' ? '请选择产品' : ''
  const q = Number(orderForm.cardQty)
  orderErrors.cardQty = Number.isInteger(q) && q >= 1 && q <= 200000 ? '' : '卡量须为 1~200,000 的整数'
  return !orderErrors.channelId && !orderErrors.productId && !orderErrors.cardQty
}

async function submitOrder(): Promise<void> {
  if (orderSaving.value) return
  if (!validateOrder()) return
  orderSaving.value = true
  try {
    const res = await createChannelOrder({
      channelId: Number(orderForm.channelId),
      productId: Number(orderForm.productId),
      cardQty: orderForm.cardQty,
      deliverMode: orderForm.deliverMode,
      contractFileUrl: orderForm.contractFileUrl || undefined,
      remark: orderForm.remark.trim() || undefined,
      requestId: orderForm.requestId,
    })
    success(`已代下单 ${res?.orderNo ?? ''}，金额 ${formatMoney(res?.totalAmount)}，待付款`)
    orderVisible.value = false
    await loadOrders()
  } catch (e) {
    showApiError(e, '代下单失败')
  } finally {
    orderSaving.value = false
  }
}

// ---- 收款确认 ----
const payVisible = ref(false)
const paySaving = ref(false)
const payForm = reactive({ id: 0, orderNo: '', payTime: formatDateTimeFull(new Date()), payAmount: '', voucherUrl: '' })
const payErrors = reactive({ payTime: '', payAmount: '' })

function openPayConfirm(o: ChannelOrder): void {
  Object.assign(payForm, { id: o.id, orderNo: o.orderNo, payTime: formatDateTimeFull(new Date()), payAmount: o.totalAmount ?? '', voucherUrl: '' })
  payErrors.payTime = ''
  payErrors.payAmount = ''
  payVisible.value = true
}

async function submitPayConfirm(): Promise<void> {
  if (paySaving.value) return
  payErrors.payTime = ''
  payErrors.payAmount = ''
  if (!payForm.payTime) payErrors.payTime = '请选择收款时间'
  else if (!(Number(payForm.payAmount) > 0)) payErrors.payAmount = '请填写收款金额'
  if (payErrors.payTime || payErrors.payAmount) return
  const ok = await confirmBox(`确认团购单 ${payForm.orderNo} 已收款 ${formatMoney(payForm.payAmount)}？确认后进入执行中。`, '收款确认', { type: 'warning' })
  if (!ok) return
  paySaving.value = true
  try {
    await payConfirmChannelOrder(payForm.id, { payTime: payForm.payTime, payAmount: Number(payForm.payAmount).toFixed(2), voucherUrl: payForm.voucherUrl || undefined })
    success('收款已确认，团购单进入执行中')
    payVisible.value = false
    await loadOrders()
  } catch (e) {
    showApiError(e, '确认失败')
  } finally {
    paySaving.value = false
  }
}

// ---- 生成兑换码 ----
const codesVisible = ref(false)
const codesSaving = ref(false)
const codesForm = reactive({ id: 0, orderNo: '', qty: 0, maxQty: 0, redeemExpireDate: nextMarch31(), requestId: '' })
const codesError = ref('')

function openGenerateCodes(o: ChannelOrder): void {
  Object.assign(codesForm, {
    id: o.id,
    orderNo: o.orderNo,
    qty: Math.max(0, o.cardQty - (o.generatedCount ?? 0)),
    maxQty: Math.max(0, o.cardQty - (o.generatedCount ?? 0)),
    redeemExpireDate: nextMarch31(),
    requestId: uuid(),
  })
  codesError.value = ''
  codesVisible.value = true
}

async function submitGenerateCodes(): Promise<void> {
  if (codesSaving.value) return
  codesError.value = ''
  if (!(codesForm.qty >= 1 && codesForm.qty <= codesForm.maxQty)) codesError.value = `数量须在 1~${formatCount(codesForm.maxQty)} 之间`
  if (codesError.value) return
  const ok = await confirmBox(`为团购单 ${codesForm.orderNo} 生成 ${formatCount(codesForm.qty)} 个兑换码？`, '生成兑换码', { type: 'warning' })
  if (!ok) return
  codesSaving.value = true
  try {
    const res = await generateCodes(codesForm.id, { qty: codesForm.qty, redeemExpireDate: codesForm.redeemExpireDate, requestId: codesForm.requestId })
    success(`已生成 ${formatCount(res?.generated ?? codesForm.qty)} 个兑换码，批次 ${res?.batchNo ?? '—'}`)
    codesVisible.value = false
    await loadOrders()
  } catch (e) {
    codesError.value = showApiError(e, '生成失败')
  } finally {
    codesSaving.value = false
  }
}

// ---- 名单导入 ----
const importVisible = ref(false)
const importSaving = ref(false)
const importForm = reactive({ id: 0, orderNo: '', result: null as null | { total?: number; success?: number; failed?: number; errors?: ImportErrorRow[]; errorFileUrl?: string | null } })
const importError = ref('')

function openImport(o: ChannelOrder): void {
  Object.assign(importForm, { id: o.id, orderNo: o.orderNo, result: null })
  importError.value = ''
  importVisible.value = true
}

/** el-upload 的 before-upload：直接走 #92 multipart（60 秒超时） */
async function onImportFile(file: File): Promise<boolean> {
  if (importSaving.value) return false
  if (!/\.(xlsx|xls)$/i.test(file.name)) {
    importError.value = '只支持 xlsx 文件'
    return false
  }
  if (file.size > 5 * 1024 * 1024) {
    importError.value = '文件不能超过 5MB'
    return false
  }
  importSaving.value = true
  importError.value = ''
  try {
    importForm.result = await importRoster(importForm.id, file)
    success(`导入完成：成功 ${importForm.result?.success ?? 0} / ${importForm.result?.total ?? 0}`)
    await loadOrders()
  } catch (e) {
    importError.value = showApiError(e, '导入失败')
  } finally {
    importSaving.value = false
  }
  return false
}

// ---- 查看进度（兑换码列表，只显示掩码） ----
const progressVisible = ref(false)
const progressLoading = ref(false)
const progressOrder = ref<ChannelOrder | null>(null)
const progressCodes = ref<RedeemCode[]>([])
const progressTotal = ref(0)
const progressStatus = ref<number | ''>('')
const progressKeyword = ref('')
const progressPager = usePaging()

async function openProgress(o: ChannelOrder): Promise<void> {
  progressOrder.value = o
  progressVisible.value = true
  progressStatus.value = ''
  progressKeyword.value = ''
  progressPager.pageNo.value = 1
  await loadCodes()
}

async function loadCodes(): Promise<void> {
  if (!progressOrder.value) return
  progressLoading.value = true
  try {
    const page = await fetchChannelOrderCodes(progressOrder.value.id, { status: progressStatus.value, keyword: progressKeyword.value.trim(), pageNo: progressPager.pageNo.value, pageSize: progressPager.pageSize.value })
    progressCodes.value = page?.list ?? []
    progressTotal.value = page?.total ?? 0
  } catch (e) {
    showApiError(e, '兑换码列表加载失败')
  } finally {
    progressLoading.value = false
  }
}

function searchCodes(): void {
  progressPager.pageNo.value = 1
  loadCodes()
}

const canPay = (o: ChannelOrder) => o.status === 1
const canImport = (o: ChannelOrder) => o.status === 2 && o.deliverMode === 2
const canCodes = (o: ChannelOrder) => o.status === 2 && o.deliverMode === 1

onMounted(() => {
  loadChannels()
  loadChannelOptions()
  loadProducts()
})

defineExpose({
  loadChannels,
  loadOrders,
  openCreateChannel,
  openEditChannel,
  saveChannel,
  toggleChannel,
  copyEntry,
  downloadEntryQr,
  openCreateOrder,
  submitOrder,
  openPayConfirm,
  submitPayConfirm,
  openGenerateCodes,
  submitGenerateCodes,
  openImport,
  onImportFile,
  openProgress,
  loadCodes,
  orderForm,
  channelForm,
  previewPrice,
  previewTotal,
  matchRule,
  activeTab,
})
</script>

<template>
  <div class="page">
    <el-tabs v-model="activeTab" @tab-change="switchOrders">
      <!-- ============ 单位 ============ -->
      <el-tab-pane label="单位" name="channels">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="{ status: statusFilter }" class="toolbar-filters" @submit.prevent="searchChannels">
              <el-form-item label="状态">
                <el-select v-model="statusFilter" clearable placeholder="全部" style="width: 120px" @change="searchChannels">
                  <el-option label="启用" :value="1" />
                  <el-option label="停用" :value="0" />
                </el-select>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button @click="resetChannelFilter">重置</el-button>
              <el-button type="primary" @click="openCreateChannel">新建单位</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="channels" v-loading="loading" empty-text="没有符合条件的单位">
              <el-table-column prop="channelName" label="单位名称" min-width="120" />
              <el-table-column label="类型" width="64">
                <template #default="{ row }">{{ unitTypeText(row.unitType ?? 1) }}</template>
              </el-table-column>
              <el-table-column prop="contactName" label="经办人" width="96" />
              <el-table-column label="手机号" width="116">
                <template #default="{ row }"><span class="num">{{ row.contactMobileMask || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="入口链接" min-width="380">
                <template #default="{ row }">
                  <div v-if="row.entryUrl" class="link-cell">
                    <span class="link-text num">{{ row.entryUrl }}</span>
                    <el-button link type="primary" @click="copyEntry(row.entryUrl)">复制</el-button>
                    <el-button link type="primary" @click="downloadEntryQr(row)">下载二维码</el-button>
                  </div>
                  <span v-else>—</span>
                </template>
              </el-table-column>
              <el-table-column label="邀请码" width="88">
                <template #default="{ row }"><span class="num">{{ row.inviteCode || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="状态" width="72">
                <template #default="{ row }"><StatusTag :text="onOffText(row.status ?? 1)" :type="row.status === 1 ? 'success' : 'info'" /></template>
              </el-table-column>
              <el-table-column label="团购单" width="64" align="right">
                <template #default="{ row }"><span class="num">{{ formatCount(row.orderCount ?? 0) }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="openEditChannel(row)">编辑</el-button>
                  <el-button link :type="row.status === 1 ? 'danger' : 'primary'" @click="toggleChannel(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadChannels" />
          </section>
        </div>
      </el-tab-pane>

      <!-- ============ 团购单 ============ -->
      <el-tab-pane label="团购单" name="orders">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="{ channelId: orderChannel }" class="toolbar-filters" @submit.prevent="searchOrders">
              <el-form-item label="单位">
                <el-select v-model="orderChannel" clearable filterable placeholder="全部" style="width: 220px" @change="searchOrders">
                  <el-option v-for="c in channelOptions" :key="c.id" :label="c.channelName" :value="c.id" />
                </el-select>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button @click="resetOrderFilter">重置</el-button>
              <el-button type="primary" @click="openCreateOrder">代下单</el-button>
            </div>
          </div>
          <section class="panel">
            <el-alert v-if="orderError" type="warning" :closable="false" :title="orderError" show-icon style="margin-bottom: 8px" />
            <el-table :data="orders" v-loading="orderPager.loading.value" empty-text="没有符合条件的团购单">
              <el-table-column label="单号" min-width="170">
                <template #default="{ row }"><span class="num">{{ row.orderNo }}</span></template>
              </el-table-column>
              <el-table-column label="单位" min-width="130">
                <template #default="{ row }">{{ channelNameOf(row) }}</template>
              </el-table-column>
              <el-table-column label="来源" width="110">
                <template #default="{ row }">{{ sourceText(row.source) }}</template>
              </el-table-column>
              <el-table-column label="卡量" width="80" align="right">
                <template #default="{ row }"><span class="num">{{ formatCount(row.cardQty) }}</span></template>
              </el-table-column>
              <el-table-column label="单价" width="90" align="right">
                <template #default="{ row }"><span class="num">{{ formatMoney(row.unitPrice) }}</span></template>
              </el-table-column>
              <el-table-column label="金额" width="110" align="right">
                <template #default="{ row }"><span class="num">{{ formatMoney(row.totalAmount) }}</span></template>
              </el-table-column>
              <el-table-column label="付款" width="80">
                <template #default="{ row }">{{ payStatusText(row.payStatus) }}</template>
              </el-table-column>
              <el-table-column label="发放" width="90">
                <template #default="{ row }">{{ deliverModeText(row.deliverMode) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="90">
                <template #default="{ row }"><StatusTag :text="channelOrderStatusText(row.status, row.statusName)" :type="channelOrderStatusTagType(row.status)" :variant="row.status === 1 ? 'tag' : 'dot'" /></template>
              </el-table-column>
              <el-table-column label="操作" width="190" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="openProgress(row)">进度</el-button>
                  <el-button v-if="canPay(row)" link type="primary" @click="openPayConfirm(row)">收款确认</el-button>
                  <el-button v-if="canCodes(row)" link type="primary" @click="openGenerateCodes(row)">生成兑换码</el-button>
                  <el-button v-if="canImport(row)" link type="primary" @click="openImport(row)">名单导入</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="orderPager.pageNo.value" v-model:page-size="orderPager.pageSize.value" :total="orderPager.total.value" layout="total, prev, pager, next" class="pager" @current-change="loadOrders" />
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 建档 / 编辑 -->
    <el-drawer v-model="channelVisible" :title="channelForm.id ? '编辑单位' : '新建单位'" size="480px" destroy-on-close>
      <el-form label-width="110px" @submit.prevent>
        <el-form-item label="单位名称" required :error="channelError"><el-input v-model="channelForm.channelName" maxlength="50" /></el-form-item>
        <el-form-item label="单位类型">
          <el-radio-group v-model="channelForm.unitType">
            <el-radio v-for="o in UNIT_TYPE_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="经办人姓名" required><el-input v-model="channelForm.contactName" maxlength="20" /></el-form-item>
        <el-form-item label="经办人手机号" :required="!channelForm.id">
          <el-input v-model="channelForm.contactMobile" maxlength="11" :placeholder="channelForm.id ? '不修改请留空' : '11 位手机号'" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="channelForm.remark" type="textarea" :rows="2" maxlength="200" /></el-form-item>
        <el-form-item v-if="channelForm.id" label="状态"><el-switch v-model="channelForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="channelVisible = false">取消</el-button>
        <el-button type="primary" :loading="channelSaving" @click="saveChannel">保存</el-button>
      </template>
    </el-drawer>

    <!-- 入口链接与邀请码 -->
    <el-dialog v-model="entryVisible" title="入口链接" width="520px">
      <el-descriptions :column="1" size="small">
        <el-descriptions-item label="单位">{{ entry.channelName }}</el-descriptions-item>
        <el-descriptions-item label="邀请码"><b class="num">{{ entry.inviteCode || '—' }}</b></el-descriptions-item>
        <el-descriptions-item label="入口链接"><span class="link-text num">{{ entry.entryUrl || '—' }}</span></el-descriptions-item>
      </el-descriptions>
      <p class="entry-note">把入口链接发给工会经办人，经办人用建档手机号登录后自助下单。</p>
      <template #footer>
        <el-button @click="entryVisible = false">关闭</el-button>
        <el-button :disabled="!entry.entryUrl" @click="downloadEntryQr(entry)">下载二维码</el-button>
        <el-button type="primary" :disabled="!entry.entryUrl" @click="copyEntry(entry.entryUrl)">{{ entryCopied ? '已复制' : '复制链接' }}</el-button>
      </template>
    </el-dialog>

    <!-- 代下单 -->
    <el-dialog v-model="orderVisible" title="代下单" width="560px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="单位" required :error="orderErrors.channelId">
          <el-select v-model="orderForm.channelId" filterable placeholder="请选择" style="width: 100%">
            <el-option v-for="c in channelOptions" :key="c.id" :label="c.channelName" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="产品" required :error="orderErrors.productId">
          <el-select v-model="orderForm.productId" placeholder="请选择" style="width: 100%" @change="loadPriceRules">
            <el-option v-for="p in productOptions" :key="p.id" :label="p.productName" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡量" required :error="orderErrors.cardQty">
          <el-input-number v-model="orderForm.cardQty" :min="1" :max="200000" :step="1000" controls-position="right" style="width: 180px" />
          <span class="unit">张，1~200,000</span>
        </el-form-item>
        <el-form-item label="单价"><span class="num">{{ previewPrice ? formatMoney(previewPrice) : '—' }}</span></el-form-item>
        <el-form-item label="金额"><b class="num">{{ previewTotal ? formatMoney(previewTotal) : '—' }}</b></el-form-item>
        <el-form-item label="发放方式" required>
          <el-radio-group v-model="orderForm.deliverMode">
            <el-radio v-for="o in DELIVER_MODE_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="合同">
          <UploadField v-model="orderForm.contractFileUrl" biz-type="contract" hint="PDF 或图片，可不传" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="orderForm.remark" maxlength="200" placeholder="如：合同号" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="orderVisible = false">取消</el-button>
        <el-button type="primary" :loading="orderSaving" @click="submitOrder">提交团购单</el-button>
      </template>
    </el-dialog>

    <!-- 收款确认 -->
    <el-dialog v-model="payVisible" title="收款确认" width="480px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="团购单"><span class="num">{{ payForm.orderNo }}</span></el-form-item>
        <el-form-item label="收款时间" required :error="payErrors.payTime">
          <el-date-picker v-model="payForm.payTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择收款时间" style="width: 100%" />
        </el-form-item>
        <el-form-item label="收款金额" required :error="payErrors.payAmount">
          <el-input v-model="payForm.payAmount"><template #append>元</template></el-input>
        </el-form-item>
        <el-form-item label="回单">
          <UploadField v-model="payForm.voucherUrl" biz-type="voucher" hint="图片或 PDF，可不传" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="paySaving" @click="submitPayConfirm">确认收款</el-button>
      </template>
    </el-dialog>

    <!-- 生成兑换码 -->
    <el-dialog v-model="codesVisible" title="生成兑换码" width="480px" destroy-on-close>
      <el-form label-width="110px" @submit.prevent>
        <el-form-item label="团购单"><span class="num">{{ codesForm.orderNo }}</span></el-form-item>
        <el-form-item label="数量" required :error="codesError">
          <el-input-number v-model="codesForm.qty" :min="1" :max="codesForm.maxQty || 1" controls-position="right" style="width: 180px" />
          <span class="unit">最多 {{ formatCount(codesForm.maxQty) }} 个</span>
        </el-form-item>
        <el-form-item label="兑换截止日">
          <el-date-picker v-model="codesForm.redeemExpireDate" type="date" value-format="YYYY-MM-DD" style="width: 180px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="codesVisible = false">取消</el-button>
        <el-button type="primary" :loading="codesSaving" @click="submitGenerateCodes">生成</el-button>
      </template>
    </el-dialog>

    <!-- 名单导入 -->
    <el-dialog v-model="importVisible" title="名单导入" width="560px" destroy-on-close>
      <div class="import-head">
        <span class="num">{{ importForm.orderNo }}</span>
        <el-upload :show-file-list="false" accept=".xlsx,.xls" :before-upload="onImportFile" :disabled="importSaving">
          <el-button type="primary" :loading="importSaving">{{ importSaving ? '导入中' : '选择 xlsx 文件' }}</el-button>
        </el-upload>
      </div>
      <p class="import-note">xlsx 三列：姓名、手机号、身份证号，首行表头。单次不超过 5MB。</p>
      <div v-if="importError" class="form-error" role="alert">{{ importError }}</div>
      <div v-if="importForm.result" class="import-result">
        <h4 class="section-title">导入结果</h4>
        <el-descriptions :column="3" size="small">
          <el-descriptions-item label="总行数"><span class="num">{{ importForm.result.total ?? '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="成功"><b class="num text-ok">{{ importForm.result.success ?? '—' }}</b></el-descriptions-item>
          <el-descriptions-item label="失败"><b class="num text-danger">{{ importForm.result.failed ?? '—' }}</b></el-descriptions-item>
        </el-descriptions>
        <el-table :data="importForm.result.errors ?? []" empty-text="没有错误行" max-height="240" class="import-table">
          <el-table-column label="行号" width="80">
            <template #default="{ row }"><span class="num">{{ row.row }}</span></template>
          </el-table-column>
          <el-table-column prop="reason" label="失败原因" min-width="200" />
          <el-table-column prop="value" label="内容" min-width="140" />
        </el-table>
        <div v-if="importForm.result.errorFileUrl" class="import-error-file">
          <el-link type="primary" :href="importForm.result.errorFileUrl" target="_blank">下载错误行</el-link>
        </div>
      </div>
      <template #footer><el-button @click="importVisible = false">关闭</el-button></template>
    </el-dialog>

    <!-- 查看进度 / 兑换码列表 -->
    <el-drawer v-model="progressVisible" :title="`团购单 ${progressOrder?.orderNo ?? ''}`" size="640px">
      <template v-if="progressOrder">
        <el-descriptions :column="2" size="small">
          <el-descriptions-item label="单位">{{ channelNameOf(progressOrder) }}</el-descriptions-item>
          <el-descriptions-item label="状态"><StatusTag :text="channelOrderStatusText(progressOrder.status, progressOrder.statusName)" :type="channelOrderStatusTagType(progressOrder.status)" /></el-descriptions-item>
          <el-descriptions-item label="卡量"><span class="num">{{ formatCount(progressOrder.cardQty) }}</span></el-descriptions-item>
          <el-descriptions-item label="发放方式">{{ deliverModeText(progressOrder.deliverMode) }}</el-descriptions-item>
          <el-descriptions-item label="金额"><span class="num">{{ formatMoney(progressOrder.totalAmount) }}</span></el-descriptions-item>
          <el-descriptions-item label="付款">{{ payStatusText(progressOrder.payStatus) }}</el-descriptions-item>
          <el-descriptions-item label="创建时间"><span class="num">{{ formatDateTime(progressOrder.createTime) || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="备注">{{ progressOrder.remark || '—' }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="section-title">兑换码</h4>
        <div class="code-filters">
          <el-select v-model="progressStatus" clearable placeholder="全部状态" style="width: 130px" @change="searchCodes">
            <el-option label="未使用" :value="0" />
            <el-option label="已使用" :value="1" />
            <el-option label="已作废" :value="2" />
          </el-select>
          <el-input v-model="progressKeyword" placeholder="按兑换码搜索" clearable style="width: 180px" @keyup.enter="searchCodes" @clear="searchCodes" />
          <el-button @click="searchCodes">查询</el-button>
          <span class="muted num">共 {{ formatCount(progressTotal) }} 个</span>
        </div>
        <el-table :data="progressCodes" v-loading="progressLoading" empty-text="还没有兑换码">
          <el-table-column label="兑换码" width="160">
            <template #default="{ row }"><span class="num">{{ row.codeMask }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }"><StatusTag :text="redeemStatusText(row.status, row.statusName)" :type="row.status === 0 ? 'primary' : row.status === 1 ? 'success' : 'info'" /></template>
          </el-table-column>
          <el-table-column label="使用时间" min-width="160">
            <template #default="{ row }"><span class="num">{{ row.usedTime || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="作废原因" min-width="160">
            <template #default="{ row }">{{ row.invalidReason || '—' }}</template>
          </el-table-column>
        </el-table>
        <el-pagination v-model:current-page="progressPager.pageNo.value" v-model:page-size="progressPager.pageSize.value" :total="progressTotal" layout="total, prev, pager, next" class="pager" @current-change="loadCodes" />
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.link-cell {
  display: flex;
  align-items: center;
  gap: 4px;
}
.link-text {
  font-size: var(--fs-small);
  color: var(--yq-text-2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  min-width: 0;
}
.unit {
  margin-left: 8px;
  color: var(--yq-text-3);
  font-size: var(--fs-small);
}
.entry-note,
.import-note {
  margin: 12px 0 0;
  font-size: var(--fs-small);
  color: var(--yq-text-3);
}
.import-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.import-result {
  margin-top: 16px;
}
.import-table {
  margin-top: 8px;
}
.import-error-file {
  margin-top: 8px;
}
.section-title {
  margin: 20px 0 8px;
  font-size: 15px;
  font-weight: 600;
  color: var(--yq-text);
}
.code-filters {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
</style>
