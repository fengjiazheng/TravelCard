<script setup lang="ts">
// G2 合同与发票（文档 4.3 G2）：#40 详情；合同上传（#98 → #43）；开票信息（#44）；「提交」正式提交（#42）
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import FilePicker from '../components/FilePicker.vue'
import { fetchOrder, saveContract, saveInvoice, submitOrder, type ChannelOrder, type PayAccount } from '../api/order'
import { uploadFile } from '../api/upload'
import { channelInfo } from '../utils/session'
import { orderStatusTagClass, orderStatusText } from '../utils/status'
import { isValidTaxNo } from '../utils/validate'
import { uuid } from '../utils/uuid'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { confirmDialog, loading, hideLoading, toast } from '../utils/feedback'
import { formatMoney } from '../utils/format'

const route = useRoute()
const router = useRouter()

const orderId = computed(() => Number(route.params.id))
const order = ref<ChannelOrder | null>(null)
const loadingOrder = ref(false)

const payAccount = computed<PayAccount | null>(() => order.value?.payAccount ?? order.value?.bankAccount ?? null)
/** 后端字段名容错：accountName|name|accountNameMask / bankName|bank / accountNo|account */
const payName = computed(() => payAccount.value?.accountName || payAccount.value?.name || payAccount.value?.accountNameMask || '')
const payBank = computed(() => payAccount.value?.bankName || payAccount.value?.bank || '')
const payNo = computed(() => payAccount.value?.accountNo || payAccount.value?.account || '')
const canReplaceContract = computed(() => order.value?.status === 0 || order.value?.status === 1)
const isPaid = computed(() => order.value?.status === 2 || order.value?.payStatus === 1)
const isSubmitted = computed(() => order.value?.status === 1)
const defaultTitle = computed(() => channelInfo().channelName || '')
const statusText = computed(() => orderStatusText(order.value?.status, order.value?.statusName))
/** '¥1,760,000.00' → '1,760,000.00'（¥ 用小号单独渲染） */
const amountNum = computed(() => formatMoney(order.value?.totalAmount).replace('¥', ''))

// ---- 合同 ----
const uploading = ref(false)
const contractUrl = ref('')
const contractError = ref('')

async function onContractFile(file: File): Promise<void> {
  if (uploading.value) return
  uploading.value = true
  contractError.value = ''
  loading('上传合同中…')
  try {
    const res = await uploadFile(file, 'contract')
    const saved = await saveContract(orderId.value, res.url)
    contractUrl.value = saved?.contractFileUrl || res.url
    toast('合同已上传')
  } catch (e) {
    contractError.value = apiErrorCode(e) === 1001 ? apiErrorMessage(e) : apiErrorMessage(e, '上传失败')
  } finally {
    hideLoading()
    uploading.value = false
  }
}

// ---- 开票信息 ----
const invoice = reactive({ invoiceTitle: '', invoiceTaxNo: '', invoiceType: 1 as 1 | 2 })
const invoiceErrors = reactive({ invoiceTitle: '', invoiceTaxNo: '' })
const invoiceSaving = ref(false)
const invoiceDone = ref(false)

function validateInvoice(): boolean {
  invoiceErrors.invoiceTitle = invoice.invoiceTitle.trim() ? '' : '请填写发票抬头'
  invoiceErrors.invoiceTaxNo = isValidTaxNo(invoice.invoiceTaxNo) ? '' : '税号须为 15 / 18 / 20 位数字字母'
  return !invoiceErrors.invoiceTitle && !invoiceErrors.invoiceTaxNo
}

async function submitInvoice(): Promise<void> {
  if (invoiceSaving.value) return
  if (!validateInvoice()) return
  invoiceSaving.value = true
  try {
    await saveInvoice(orderId.value, { invoiceTitle: invoice.invoiceTitle.trim(), invoiceTaxNo: invoice.invoiceTaxNo.trim().toUpperCase(), invoiceType: invoice.invoiceType })
    invoiceDone.value = true
    toast('开票信息已保存')
  } catch (e) {
    invoiceErrors.invoiceTaxNo = apiErrorMessage(e)
  } finally {
    invoiceSaving.value = false
  }
}

// ---- 收款账户逐项复制 ----
async function copyText(text: string | undefined): Promise<void> {
  const value = (text ?? '').trim()
  if (!value) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value)
      toast('已复制')
      return
    }
  } catch {
    /* 走下面的失败提示 */
  }
  toast('复制失败，请长按选中后复制')
}

// ---- 正式提交 ----
const submitting = ref(false)

async function onSubmitOrder(): Promise<void> {
  if (submitting.value) return
  const ok = await confirmDialog('提交团购单', '提交后请按收款账户对公转账，并备注团购单号。运营确认收款后进入下一步。', '提交')
  if (!ok) return
  submitting.value = true
  try {
    await submitOrder(orderId.value, uuid())
    toast('团购单已提交')
    router.replace('/')
  } catch (e) {
    // 1001（未上传合同 / 已提交）直接展示 msg
    toast(apiErrorMessage(e))
  } finally {
    submitting.value = false
  }
}

/** 「下一步」：只有执行中才能进发放；未付款时提示 */
function nextStep(): void {
  const o = order.value
  if (!o) return
  if (o.status !== 2) {
    toast('运营确认收款后才能进入下一步')
    return
  }
  router.push(o.deliverMode === 2 ? `/orders/${o.id}/import` : `/orders/${o.id}/codes`)
}

async function load(): Promise<void> {
  loadingOrder.value = true
  try {
    const o = await fetchOrder(orderId.value)
    order.value = o
    contractUrl.value = o.contractFileUrl || ''
    if (o.invoice?.invoiceTitle) {
      invoice.invoiceTitle = o.invoice.invoiceTitle
      invoice.invoiceTaxNo = o.invoice.invoiceTaxNo ?? ''
      invoice.invoiceType = o.invoice.invoiceType === 2 ? 2 : 1
    } else {
      invoice.invoiceTitle = defaultTitle.value || o.channelName || ''
    }
  } catch (e) {
    if (apiErrorCode(e) === 2002) {
      toast('非本单位团购单')
      router.replace('/')
    } else {
      toast(apiErrorMessage(e, '团购单加载失败'))
    }
  } finally {
    loadingOrder.value = false
  }
}

onMounted(load)

defineExpose({ load, onContractFile, submitInvoice, onSubmitOrder, nextStep, invoice, contractUrl, order })
</script>

<template>
  <div class="page">
    <PageHeader title="合同与发票" />
    <StepBar :current="1" />

    <!-- 这张单 -->
    <section class="card">
      <div v-if="loadingOrder && !order" class="muted" aria-busy="true">加载中…</div>
      <template v-else-if="order">
        <div class="order-line">
          <span class="num order-no">{{ order.orderNo }}</span>
          <span class="tag" :class="orderStatusTagClass(order.status)">{{ statusText }}</span>
        </div>
        <span class="amount"><span class="cur">¥</span>{{ amountNum }}</span>
        <div class="muted">
          <span class="num">{{ order.cardQty?.toLocaleString() }}</span> 张，单价 <span class="num">{{ formatMoney(order.unitPrice) }}</span>
        </div>
      </template>
    </section>

    <!-- 合同 -->
    <section class="card">
      <h2 class="ttl">合同</h2>
      <div v-if="contractUrl" class="contract-line">
        <a :href="contractUrl" target="_blank" rel="noopener">查看已上传的合同</a>
        <span class="muted">{{ canReplaceContract ? '付款确认前可替换' : '付款确认后不可替换' }}</span>
      </div>
      <FilePicker
        v-if="canReplaceContract"
        accept=".pdf,.png,.jpg,.jpeg"
        :max-size="20 * 1024 * 1024"
        :text="contractUrl ? '替换合同' : '上传合同'"
        hint="PDF 或图片，不超过 20MB"
        @file="onContractFile"
      />
      <div v-else-if="!contractUrl" class="muted">还没有上传合同。付款确认后不可替换，请联系运营</div>
      <div v-if="contractError" class="form-error" role="alert">{{ contractError }}</div>
      <div v-if="uploading" class="muted">上传中…</div>
    </section>

    <!-- 开票信息 -->
    <section class="card">
      <h2 class="ttl">开票信息</h2>
      <div class="field">
        <label for="invoice-title">抬头</label>
        <input id="invoice-title" v-model="invoice.invoiceTitle" maxlength="60" placeholder="默认单位名称" />
        <div v-if="invoiceErrors.invoiceTitle" class="err">{{ invoiceErrors.invoiceTitle }}</div>
      </div>
      <div class="field">
        <label for="invoice-tax">税号</label>
        <input id="invoice-tax" v-model="invoice.invoiceTaxNo" maxlength="20" placeholder="15 / 18 / 20 位" />
        <div v-if="invoiceErrors.invoiceTaxNo" class="err">{{ invoiceErrors.invoiceTaxNo }}</div>
      </div>
      <div class="field">
        <label>票种</label>
        <div class="radio-row">
          <button type="button" :class="{ on: invoice.invoiceType === 1 }" @click="invoice.invoiceType = 1">增值税专用发票</button>
          <button type="button" :class="{ on: invoice.invoiceType === 2 }" @click="invoice.invoiceType = 2">普通发票</button>
        </div>
      </div>
      <button type="button" class="btn-ghost" :disabled="invoiceSaving" @click="submitInvoice">{{ invoiceDone ? '重新保存' : '保存开票信息' }}</button>
    </section>

    <!-- 收款账户 -->
    <section class="card">
      <h2 class="ttl">收款账户</h2>
      <template v-if="payAccount">
        <div class="row copyable">
          <span class="k">户名</span>
          <span class="v">{{ payName }}</span>
          <button type="button" class="btn-sm" @click="copyText(payName)">复制</button>
        </div>
        <div class="row copyable">
          <span class="k">开户行</span>
          <span class="v">{{ payBank }}</span>
          <button type="button" class="btn-sm" @click="copyText(payBank)">复制</button>
        </div>
        <div class="row copyable">
          <span class="k">账号</span>
          <span class="v mono">{{ payNo }}</span>
          <button type="button" class="btn-sm" @click="copyText(payNo)">复制</button>
        </div>
      </template>
      <div v-else class="muted">收款账户由运营确认后提供，转账前请联系运营</div>
      <p class="note">转账请备注团购单号{{ order?.orderNo ? `「${order.orderNo}」` : '' }}</p>
    </section>

    <div class="dock btnrow">
      <template v-if="isPaid">
        <button type="button" class="btn-ghost" disabled>已确认收款</button>
        <button type="button" class="btn-primary" @click="nextStep">{{ order?.deliverMode === 2 ? '下一步：名单导入' : '下一步：兑换码' }}</button>
      </template>
      <template v-else>
        <button type="button" class="btn-ghost" @click="nextStep">{{ order?.deliverMode === 2 ? '下一步：名单导入' : '下一步：兑换码' }}</button>
        <button type="button" class="btn-primary" :disabled="submitting" @click="onSubmitOrder">{{ isSubmitted ? '已提交，等待确认收款' : submitting ? '提交中…' : '提交团购单' }}</button>
      </template>
    </div>
  </div>
</template>

<style scoped>
.order-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.order-no {
  font-size: var(--fs-body);
  font-weight: 600;
  word-break: break-all;
}
.amount {
  display: block;
}
.contract-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  margin-bottom: 8px;
}
.contract-line a {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  color: var(--yq-ink);
  font-weight: 600;
  text-decoration: none;
}
.copyable .v {
  font-weight: 400;
}
.copyable .btn-sm {
  flex: none;
  align-self: center;
  padding: 6px 12px;
}
</style>
