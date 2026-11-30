<script setup lang="ts">
// B3 订单管理：#56~#59 订单 / 详情 / 线下收款登记 / 手工开卡；#60~#63 退款审核（页签）
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchOrderDetail, fetchOrders, manualOpen, offlinePay, type OrderDetail, type OrderRow } from '../api/order'
import { acceptRefund, approveRefund, fetchRefunds, rejectRefund, type RefundRow } from '../api/refund'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import UploadField from '../components/base/UploadField.vue'
import { CHANNEL_TYPE_OPTIONS, CARD_STATUS_OPTIONS, REFUND_STATUS_OPTIONS, cardStatusTagType, cardStatusText, channelTypeText, refundActions, refundStatusTagType, refundStatusText, REFUND_ACTION_LABELS, type TagType } from '../utils/trade'
import { formatDateTime, formatMoney } from '../utils/format'
import { formatDateTimeFull, rangeToDateTime } from '../utils/date'
import { apiErrorCode } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { currentRole, hasRole } from '../utils/roles'

const route = useRoute()
const role = currentRole()
const canOps = computed(() => hasRole('OPERATOR'))

const activeTab = ref<'orders' | 'refunds'>('orders')

/** #56 列表项按后端实际字段读：卡量 cardQty、支付方式 payChannel、订单状态 orderStatus、业务类型 bizType */
type OrderListRow = OrderRow & {
  cardQty?: number
  payChannel?: string
  orderStatus?: number
  orderStatusName?: string
  bizType?: number
  bizName?: string
}
/** #57 详情里退款 / 发票是平铺字段，日志是 operatorName / summary */
type OrderDetailView = OrderDetail & {
  cardQty?: number
  payChannel?: string
  orderStatus?: number
  orderStatusName?: string
  bizType?: number
  bizName?: string
  refundType?: number
  refundTypeName?: string
  refundStatus?: number
  refundStatusName?: string
  refundAmount?: string
  refundApplyTime?: string
  refundReason?: string
  invoiceType?: number
  invoiceTitle?: string
  invoiceTaxNo?: string
  logs?: Array<{ time?: string; operatorName?: string; action?: string; summary?: string }>
}

const PAY_CHANNEL_NAMES: Record<string, string> = { mock: '微信支付', wechat: '微信支付', wx: '微信支付', wxpay: '微信支付', offline: '对公转账', transfer: '对公转账', corp: '对公转账', redeem: '兑换码', free: '无需支付' }
const ORDER_STATUS_NAMES: Record<number, string> = { 0: '待支付', 1: '已支付', 2: '已关闭', 3: '已退款' }
const REFUND_KIND_NAMES: Record<number, string> = { 1: '未实名超期', 2: '学生证驳回后 7 天未选', 3: '学生证驳回后选退款', 4: '客服受理的例外' }

function qtyOf(row: OrderListRow | OrderDetailView): number | undefined {
  return row.cardQty ?? row.qty
}
function payChannelText(v: string | null | undefined, name?: string | null): string {
  if (name) return name
  if (!v) return '—'
  return PAY_CHANNEL_NAMES[v.toLowerCase()] ?? v
}
function bizNameOf(row: OrderListRow | OrderDetailView): string {
  if (row.bizName) return row.bizName
  return row.bizType === 1 ? '购卡' : row.bizType === 2 ? '续费' : row.bizType === 3 ? '补差价' : '—'
}
function orderStatusText(row: OrderListRow | OrderDetailView): string {
  return row.orderStatusName || (row.orderStatus === undefined ? '—' : (ORDER_STATUS_NAMES[row.orderStatus] ?? '—'))
}
/** 待支付要人处理：浅底标签；其余小圆点 */
function orderStatusTone(row: OrderListRow | OrderDetailView): TagType {
  return row.orderStatus === 0 ? 'warning' : row.orderStatus === 1 ? 'success' : 'info'
}
function refundKindText(v: number | null | undefined, name?: string | null): string {
  if (name) return name
  return v === undefined || v === null ? '—' : (REFUND_KIND_NAMES[v] ?? '—')
}

// ---- 订单筛选 ----
const filters = reactive({
  orderNo: '',
  mobileTail: '',
  channelType: '' as number | '',
  cardStatus: '' as number | '',
  payType: '',
  range: null as [string, string] | null,
})
const more = ref(false)
/** 工作台待办「已支付未开卡」跳来时：接口加 unopened=true（和工作台待办同一口径），关掉标签即恢复 */
const todoOnly = ref(false)
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const orders = ref<OrderListRow[]>([])

function search(): void {
  toFirstPage()
  loadOrders()
}

function resetFilters(): void {
  Object.assign(filters, { orderNo: '', mobileTail: '', channelType: '' as number | '', cardStatus: '' as number | '', payType: '', range: null })
  search()
}

function clearTodo(): void {
  todoOnly.value = false
  resetFilters()
}

async function loadOrders(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchOrders({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      orderNo: filters.orderNo.trim() || undefined,
      mobileTail: filters.mobileTail.trim() || undefined,
      channelType: filters.channelType,
      cardStatus: filters.cardStatus,
      payType: filters.payType,
      ...rangeToDateTime(filters.range),
      unopened: todoOnly.value || undefined,
    })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await loadOrders(); return }
    orders.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '订单加载失败')
  } finally {
    loading.value = false
  }
}

// ---- 行操作按状态给 ----
/** 待支付的卡订单（购卡 / 续费 / 补差价）才能登记线下收款 */
function canOfflinePay(row: OrderListRow | OrderDetailView): boolean {
  return canOps.value && row.orderStatus === 0 && (row.bizType === 1 || row.bizType === 2 || row.bizType === 3)
}
/** 已支付的购卡订单才能手工开卡 */
function canManualOpen(row: OrderListRow | OrderDetailView): boolean {
  return canOps.value && row.orderStatus === 1 && row.bizType === 1
}

// ---- 详情抽屉 ----
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<OrderDetailView | null>(null)

async function openDetail(row: OrderListRow): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = (await fetchOrderDetail(row.orderNo)) as OrderDetailView
  } catch (e) {
    showApiError(e, '订单详情加载失败')
  } finally {
    detailLoading.value = false
  }
}

// ---- 线下收款登记（O/S） ----
const payVisible = ref(false)
const paySaving = ref(false)
const payForm = reactive({ orderNo: '', payTime: formatDateTimeFull(new Date()), payAmount: '', voucherUrl: '', remark: '' })
const payErrors = reactive({ payTime: '', payAmount: '' })

function openOfflinePay(row: OrderListRow | OrderDetailView): void {
  if (!canOps.value) return
  Object.assign(payForm, { orderNo: row.orderNo, payTime: formatDateTimeFull(new Date()), payAmount: row.payAmount ?? '', voucherUrl: '', remark: '' })
  payErrors.payTime = ''
  payErrors.payAmount = ''
  payVisible.value = true
}

async function submitOfflinePay(): Promise<void> {
  if (paySaving.value) return
  payErrors.payTime = payForm.payTime ? '' : '请选择收款时间'
  const amount = Number(payForm.payAmount)
  payErrors.payAmount = payForm.payAmount && Number.isFinite(amount) && amount > 0 ? '' : '请填写正确的收款金额'
  if (payErrors.payTime || payErrors.payAmount) return
  paySaving.value = true
  try {
    await offlinePay(payForm.orderNo, {
      payTime: payForm.payTime,
      payAmount: amount.toFixed(2),
      voucherUrl: payForm.voucherUrl || undefined,
      remark: payForm.remark.trim() || undefined,
    })
    success('收款已登记')
    payVisible.value = false
    await loadOrders()
  } catch (e) {
    showApiError(e, '登记失败')
  } finally {
    paySaving.value = false
  }
}

// ---- 手工开卡（O/S） ----
async function onManualOpen(row: OrderListRow): Promise<void> {
  if (!canOps.value) return
  const ok = await confirmBox(`确认给订单 ${row.orderNo} 开卡？`, '手工开卡')
  if (!ok) return
  try {
    const res = await manualOpen(row.orderNo)
    const n = res?.cardsCreated ?? 0
    success(n > 0 ? `已开卡 ${n} 张` : '没有需要开的卡')
    await loadOrders()
  } catch (e) {
    showApiError(e, '开卡失败')
  }
}

// ---- 退款审核 ----
const refundFilter = reactive({ refundStatus: '' as number | '' })
const refundPager = usePaging()
const refunds = ref<RefundRow[]>([])
const refundVisible = ref(false)
const refundSaving = ref(false)
const refundForm = reactive({ id: 0, action: 'accept' as 'accept' | 'approve' | 'reject', orderNo: '', remark: '', reason: '' })
const refundError = ref('')

async function loadRefunds(): Promise<void> {
  refundPager.loading.value = true
  try {
    const page = await fetchRefunds({ refundStatus: refundFilter.refundStatus, pageNo: refundPager.pageNo.value, pageSize: refundPager.pageSize.value })
    if (refundPager.retreatIfOverflowed(page?.list?.length ?? 0)) { await loadRefunds(); return }
    refunds.value = page?.list ?? []
    refundPager.total.value = page?.total ?? 0
    refundPager.loaded.value = true
  } catch (e) {
    showApiError(e, '退款列表加载失败')
  } finally {
    refundPager.loading.value = false
  }
}

function searchRefunds(): void {
  refundPager.toFirstPage()
  loadRefunds()
}

function actionsOf(row: RefundRow) {
  return refundActions(row.refundStatus, role)
}

function openRefund(row: RefundRow, action: 'accept' | 'approve' | 'reject'): void {
  Object.assign(refundForm, { id: row.id, action, orderNo: row.orderNo, remark: '', reason: '' })
  refundError.value = ''
  refundVisible.value = true
}

/** 审核并发起退款会真的退钱：先二次确认 */
async function submitRefund(): Promise<void> {
  if (refundSaving.value) return
  refundError.value = ''
  if (refundForm.action === 'accept' && !refundForm.remark.trim()) {
    refundError.value = '请填写受理意见'
    return
  }
  if (refundForm.action === 'reject' && !refundForm.reason.trim()) {
    refundError.value = '请填写驳回原因'
    return
  }
  if (refundForm.action === 'approve') {
    const ok = await confirmBox('确认通过并原路退款给用户？退款发出后不能撤销。', '审核并发起退款', { type: 'warning' })
    if (!ok) return
  }
  refundSaving.value = true
  try {
    if (refundForm.action === 'accept') await acceptRefund(refundForm.id, refundForm.remark.trim())
    else if (refundForm.action === 'approve') await approveRefund(refundForm.id)
    else await rejectRefund(refundForm.id, refundForm.reason.trim())
    success(refundForm.action === 'accept' ? '已受理，等待财务审核' : refundForm.action === 'approve' ? '退款已发起' : '已驳回')
    refundVisible.value = false
    await loadRefunds()
  } catch (e) {
    if (refundForm.action === 'approve' && apiErrorCode(e) === 5003) showApiError(e, '退款没有发出去，订单仍是待打款，请稍后重试')
    else showApiError(e, '操作失败')
  } finally {
    refundSaving.value = false
  }
}

watch(activeTab, (tab) => {
  if (tab === 'refunds' && !refundPager.loaded.value) loadRefunds()
})

onMounted(() => {
  // 工作台待办「已支付未开卡」：/orders?todo=paid-not-opened（旧链接 tab=paidUnopened）
  if (route.query.todo === 'paid-not-opened' || route.query.tab === 'paidUnopened') {
    todoOnly.value = true
  }
  loadOrders()
})

defineExpose({ loadOrders, loadRefunds, openDetail, openOfflinePay, submitOfflinePay, onManualOpen, openRefund, submitRefund, actionsOf, canOfflinePay, canManualOpen, clearTodo, todoOnly, filters, activeTab })
</script>

<template>
  <div class="page">
    <el-tabs v-model="activeTab">
      <!-- ================= 订单 ================= -->
      <el-tab-pane label="订单" name="orders">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="filters" class="toolbar-filters" @submit.prevent="search">
              <el-form-item label="订单号"><el-input v-model="filters.orderNo" placeholder="支持部分订单号" clearable style="width: 200px" @keyup.enter="search" /></el-form-item>
              <el-form-item label="手机号"><el-input v-model="filters.mobileTail" placeholder="后 4 位" maxlength="4" style="width: 110px" @keyup.enter="search" /></el-form-item>
              <el-form-item label="渠道">
                <el-select v-model="filters.channelType" clearable placeholder="全部" style="width: 110px">
                  <el-option v-for="o in CHANNEL_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
              </el-form-item>
              <el-form-item label="卡状态">
                <el-select v-model="filters.cardStatus" clearable placeholder="全部" style="width: 120px">
                  <el-option v-for="o in CARD_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
              </el-form-item>
              <template v-if="more">
                <el-form-item label="支付方式">
                  <el-select v-model="filters.payType" clearable placeholder="全部" style="width: 130px">
                    <el-option label="微信支付" value="mock" />
                    <el-option label="对公转账" value="offline" />
                    <el-option label="兑换码" value="redeem" />
                  </el-select>
                </el-form-item>
                <el-form-item label="下单时间">
                  <el-date-picker v-model="filters.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" range-separator="至" start-placeholder="开始时间" end-placeholder="结束时间" style="width: 340px" />
                </el-form-item>
              </template>
              <el-form-item>
                <el-button link type="primary" @click="more = !more">{{ more ? '收起' : '更多筛选' }}</el-button>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button @click="resetFilters">重置</el-button>
              <el-button type="primary" @click="search">查询</el-button>
            </div>
          </div>

          <section class="panel">
            <div v-if="todoOnly" class="panel-head">
              <el-tag type="warning" closable effect="light" @close="clearTodo">只看已支付未开卡的订单</el-tag>
            </div>
            <el-table :data="orders" v-loading="loading" :empty-text="todoOnly ? '没有已支付未开卡的订单' : '没有符合条件的订单'">
              <el-table-column label="订单号" min-width="180">
                <template #default="{ row }"><span class="num">{{ row.orderNo }}</span></template>
              </el-table-column>
              <el-table-column label="渠道" width="72">
                <template #default="{ row }">{{ channelTypeText(row.channelType, row.channelName) }}</template>
              </el-table-column>
              <el-table-column label="类型" width="80">
                <template #default="{ row }">{{ bizNameOf(row) }}</template>
              </el-table-column>
              <el-table-column label="卡量" width="70" align="right">
                <template #default="{ row }"><span class="num">{{ qtyOf(row) ?? '—' }}</span></template>
              </el-table-column>
              <el-table-column label="金额" width="110" align="right">
                <template #default="{ row }"><span class="num">{{ row.payAmount ? formatMoney(row.payAmount) : '—' }}</span></template>
              </el-table-column>
              <el-table-column label="支付方式" width="96">
                <template #default="{ row }">{{ payChannelText(row.payChannel ?? row.payType, row.payTypeName) }}</template>
              </el-table-column>
              <el-table-column label="订单状态" width="96">
                <template #default="{ row }"><StatusTag :text="orderStatusText(row)" :type="orderStatusTone(row)" :variant="row.orderStatus === 0 ? 'tag' : 'dot'" /></template>
              </el-table-column>
              <el-table-column label="卡状态" width="100">
                <template #default="{ row }"><StatusTag :text="cardStatusText(row.cardStatus, undefined, row.cardStatusName)" :type="cardStatusTagType(row.cardStatus)" /></template>
              </el-table-column>
              <el-table-column label="下单时间" width="150">
                <template #default="{ row }"><span class="num">{{ formatDateTime(row.createTime) }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="160" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="openDetail(row)">详情</el-button>
                  <el-button v-if="canOfflinePay(row)" link type="primary" @click="openOfflinePay(row)">登记收款</el-button>
                  <el-button v-if="canManualOpen(row)" link type="primary" @click="onManualOpen(row)">手工开卡</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadOrders" />
          </section>
        </div>
      </el-tab-pane>

      <!-- ================= 退款审核 ================= -->
      <el-tab-pane label="退款审核" name="refunds">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="refundFilter" class="toolbar-filters" @submit.prevent="searchRefunds">
              <el-form-item label="退款状态">
                <el-select v-model="refundFilter.refundStatus" clearable placeholder="全部" style="width: 150px">
                  <el-option v-for="o in REFUND_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button type="primary" @click="searchRefunds">查询</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="refunds" v-loading="refundPager.loading.value" empty-text="没有符合条件的退款">
              <el-table-column label="订单号" min-width="180">
                <template #default="{ row }"><span class="num">{{ row.orderNo }}</span></template>
              </el-table-column>
              <el-table-column label="持卡人" width="150">
                <template #default="{ row }">
                  <div>{{ row.holderMask || '—' }}</div>
                  <div v-if="row.idCardTail" class="cell-sub">证件 {{ row.idCardTail }}</div>
                </template>
              </el-table-column>
              <el-table-column label="退款类型" min-width="170">
                <template #default="{ row }">{{ refundKindText(row.refundType, row.refundTypeName) }}</template>
              </el-table-column>
              <el-table-column label="应退金额" width="110" align="right">
                <template #default="{ row }"><span class="num">{{ formatMoney(row.refundAmount) }}</span></template>
              </el-table-column>
              <el-table-column label="申请时间" width="150">
                <template #default="{ row }"><span class="num">{{ formatDateTime(row.applyTime) }}</span></template>
              </el-table-column>
              <el-table-column label="状态" width="110">
                <template #default="{ row }"><StatusTag :text="refundStatusText(row.refundStatus)" :type="refundStatusTagType(row.refundStatus)" :variant="row.refundStatus === 1 || row.refundStatus === 2 ? 'tag' : 'dot'" /></template>
              </el-table-column>
              <el-table-column label="操作" width="190" fixed="right">
                <template #default="{ row }">
                  <el-button v-for="a in actionsOf(row)" :key="a" link :type="a === 'reject' ? 'danger' : 'primary'" @click="openRefund(row, a)">{{ REFUND_ACTION_LABELS[a] }}</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="refundPager.pageNo.value" v-model:page-size="refundPager.pageSize.value" :total="refundPager.total.value" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadRefunds" />
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- ================= 详情抽屉 ================= -->
    <el-drawer v-model="detailVisible" title="订单详情" size="640px" destroy-on-close>
      <div v-loading="detailLoading" class="detail">
        <template v-if="detail">
          <el-descriptions :column="2" size="small">
            <el-descriptions-item label="订单号"><span class="num">{{ detail.orderNo }}</span></el-descriptions-item>
            <el-descriptions-item label="下单时间"><span class="num">{{ formatDateTime(detail.createTime) }}</span></el-descriptions-item>
            <el-descriptions-item label="渠道">{{ channelTypeText(detail.channelType, detail.channelName) }}</el-descriptions-item>
            <el-descriptions-item label="类型">{{ bizNameOf(detail) }}</el-descriptions-item>
            <el-descriptions-item label="产品">{{ detail.productName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="卡量"><span class="num">{{ qtyOf(detail) ?? '—' }}</span></el-descriptions-item>
            <el-descriptions-item label="实付金额"><span class="num">{{ formatMoney(detail.payAmount) }}</span></el-descriptions-item>
            <el-descriptions-item label="支付方式">{{ payChannelText(detail.payChannel ?? detail.payType, detail.payTypeName) }}</el-descriptions-item>
            <el-descriptions-item label="订单状态"><StatusTag :text="orderStatusText(detail)" :type="orderStatusTone(detail)" /></el-descriptions-item>
            <el-descriptions-item label="卡状态">{{ cardStatusText(detail.cardStatus, undefined, detail.cardStatusName) }}</el-descriptions-item>
            <el-descriptions-item label="支付时间"><span class="num">{{ formatDateTime(detail.payTime) || '—' }}</span></el-descriptions-item>
            <el-descriptions-item v-if="detail.mobileMask" label="手机号"><span class="num">{{ detail.mobileMask }}</span></el-descriptions-item>
            <el-descriptions-item v-if="detail.remark" label="备注" :span="2">{{ detail.remark }}</el-descriptions-item>
          </el-descriptions>

          <h4 class="section-title">卡</h4>
          <el-table :data="detail.cards ?? []" empty-text="还没有开卡">
            <el-table-column label="卡号" width="110">
              <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
            </el-table-column>
            <el-table-column label="持卡人" min-width="120">
              <template #default="{ row }">{{ row.holderMask || '—' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }"><StatusTag :text="cardStatusText(row.status, undefined, row.statusName)" :type="cardStatusTagType(row.status)" /></template>
            </el-table-column>
            <el-table-column label="有效期至" width="120">
              <template #default="{ row }"><span class="num">{{ row.expireDate || '—' }}</span></template>
            </el-table-column>
          </el-table>

          <template v-if="detail.refundStatus && detail.refundStatus > 0">
            <h4 class="section-title">退款</h4>
            <el-descriptions :column="2" size="small">
              <el-descriptions-item label="退款类型">{{ refundKindText(detail.refundType, detail.refundTypeName) }}</el-descriptions-item>
              <el-descriptions-item label="状态">{{ detail.refundStatusName || refundStatusText(detail.refundStatus) }}</el-descriptions-item>
              <el-descriptions-item label="金额"><span class="num">{{ formatMoney(detail.refundAmount) }}</span></el-descriptions-item>
              <el-descriptions-item label="申请时间"><span class="num">{{ formatDateTime(detail.refundApplyTime) || '—' }}</span></el-descriptions-item>
              <el-descriptions-item v-if="detail.refundReason" label="原因" :span="2">{{ detail.refundReason }}</el-descriptions-item>
            </el-descriptions>
          </template>

          <template v-if="detail.invoiceTitle">
            <h4 class="section-title">发票</h4>
            <el-descriptions :column="2" size="small">
              <el-descriptions-item label="抬头">{{ detail.invoiceTitle }}</el-descriptions-item>
              <el-descriptions-item label="税号"><span class="num">{{ detail.invoiceTaxNo || '—' }}</span></el-descriptions-item>
              <el-descriptions-item label="票种">{{ detail.invoiceType === 1 ? '增值税专用发票' : detail.invoiceType === 2 ? '普通发票' : '—' }}</el-descriptions-item>
            </el-descriptions>
          </template>

          <h4 class="section-title">操作日志</h4>
          <el-table :data="detail.logs ?? []" empty-text="暂无记录">
            <el-table-column label="时间" width="160">
              <template #default="{ row }"><span class="num">{{ row.time || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="操作人" width="120">
              <template #default="{ row }">{{ row.operatorName || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" min-width="200">
              <template #default="{ row }">{{ row.summary || row.action || '—' }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
      <template v-if="detail" #footer>
        <el-button v-if="canOfflinePay(detail)" type="primary" @click="openOfflinePay(detail)">登记收款</el-button>
        <el-button v-if="canManualOpen(detail)" @click="onManualOpen(detail)">手工开卡</el-button>
      </template>
    </el-drawer>

    <!-- ================= 线下收款登记 ================= -->
    <el-dialog v-model="payVisible" title="登记线下收款" width="520px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="订单号"><span class="num">{{ payForm.orderNo }}</span></el-form-item>
        <el-form-item label="收款时间" required :error="payErrors.payTime">
          <el-date-picker v-model="payForm.payTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择收款时间" style="width: 100%" />
        </el-form-item>
        <el-form-item label="收款金额" required :error="payErrors.payAmount">
          <el-input v-model="payForm.payAmount" placeholder="与订单金额一致"><template #append>元</template></el-input>
        </el-form-item>
        <el-form-item label="回单">
          <UploadField v-model="payForm.voucherUrl" biz-type="voucher" hint="图片或 PDF，可不传" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="payForm.remark" type="textarea" :rows="2" maxlength="200" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="paySaving" @click="submitOfflinePay">登记</el-button>
      </template>
    </el-dialog>

    <!-- ================= 退款审核 ================= -->
    <el-dialog v-model="refundVisible" :title="REFUND_ACTION_LABELS[refundForm.action]" width="480px" destroy-on-close>
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="订单号"><span class="num">{{ refundForm.orderNo }}</span></el-form-item>
        <el-form-item v-if="refundForm.action === 'accept'" label="受理意见" required>
          <el-input v-model="refundForm.remark" type="textarea" :rows="3" maxlength="200" placeholder="如：重复支付" />
        </el-form-item>
        <el-form-item v-else-if="refundForm.action === 'reject'" label="驳回原因" required>
          <el-input v-model="refundForm.reason" type="textarea" :rows="3" maxlength="200" placeholder="会通知用户" />
        </el-form-item>
        <el-form-item v-else label="说明">通过后按应退金额原路退回给用户。</el-form-item>
      </el-form>
      <div v-if="refundError" class="form-error" role="alert">{{ refundError }}</div>
      <template #footer>
        <el-button @click="refundVisible = false">取消</el-button>
        <el-button :type="refundForm.action === 'reject' ? 'danger' : 'primary'" :loading="refundSaving" @click="submitRefund">{{ refundForm.action === 'approve' ? '通过并退款' : '提交' }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.detail {
  min-height: 200px;
}
.section-title {
  margin: 20px 0 8px;
  font-size: 15px;
  font-weight: 600;
  color: var(--yq-text);
}
.cell-sub {
  font-size: var(--fs-small);
  color: var(--yq-text-3);
}
</style>
