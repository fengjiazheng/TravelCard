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
const canReplaceContract = computed(() => order.value?.status === 0 || order.value?.status === 1)
const isPaid = computed(() => order.value?.status === 2 || order.value?.payStatus === 1)
const defaultTitle = computed(() => channelInfo().channelName || '')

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
    toast('开票信息已提交')
  } catch (e) {
    invoiceErrors.invoiceTaxNo = apiErrorMessage(e)
  } finally {
    invoiceSaving.value = false
  }
}

// ---- 正式提交 ----
const submitting = ref(false)

async function onSubmitOrder(): Promise<void> {
  if (submitting.value) return
  const ok = await confirmDialog('提交团购单', '提交后进入「待付款」，请按收款信息对公转账并备注团购单号；款项由运营在后台确认后进入发放环节。', '提交')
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
    toast('款项由运营在后台确认后才能发放')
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

    <div class="card">
      <div class="row"><span class="k">团购单号</span><span class="v">{{ order?.orderNo || '—' }}</span></div>
      <div class="row"><span class="k">卡量</span><span class="v">{{ order?.cardQty?.toLocaleString() ?? '—' }} 张 · {{ formatMoney(order?.unitPrice) }}</span></div>
      <div class="row"><span class="k">订单金额</span><span class="v" style="color: var(--yq-red)">{{ formatMoney(order?.totalAmount) }}</span></div>
      <div class="row"><span class="k">状态</span><span class="v">{{ order?.statusName || (order?.status === 2 ? '执行中' : order?.status === 1 ? '待付款' : '待提交') }}</span></div>
    </div>

    <!-- ① 盖章合同 -->
    <div class="card">
      <div class="ttl">① 盖章合同</div>
      <div v-if="contractUrl" class="muted" style="margin-bottom: 6px">已上传：<a :href="contractUrl" target="_blank" class="link">查看文件</a><span v-if="canReplaceContract">（付款确认前可替换）</span><span v-else class="text-danger">（付款确认后不可替换）</span></div>
      <FilePicker v-if="canReplaceContract" accept=".pdf,.png,.jpg,.jpeg" :max-size="20 * 1024 * 1024" text="上传 / 替换合同" hint="PDF / 图片，≤ 20MB；付款确认前可替换" @file="onContractFile" />
      <div v-else-if="!contractUrl" class="muted">未上传合同（付款确认后不可替换，请联系运营）</div>
      <div v-if="contractError" class="form-error">{{ contractError }}</div>
      <div v-if="uploading" class="muted">上传中…</div>
    </div>

    <!-- ② 开票信息 -->
    <div class="card">
      <div class="ttl">② 开票信息</div>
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
      <button type="button" class="btn-ghost" :disabled="invoiceSaving" @click="submitInvoice">{{ invoiceDone ? '已提交 · 重新提交' : '提交开票信息' }}</button>
      <div class="muted" style="margin-top: 6px">财务后台开票并回传，经办端只读。</div>
    </div>

    <!-- ③ 收款信息 -->
    <div class="card">
      <div class="ttl">③ 收款信息（对公转账）</div>
      <template v-if="payAccount">
        <div class="row"><span class="k">户名</span><span class="v">{{ payAccount.accountName || payAccount.accountNameMask || '—' }}</span></div>
        <div class="row"><span class="k">开户行</span><span class="v">{{ payAccount.bankName || '—' }}</span></div>
        <div class="row"><span class="k">账号</span><span class="v mono">{{ payAccount.accountNo || '—' }}</span></div>
      </template>
      <div v-else class="muted">收款账户由运营在后台确认，转账前请联系运营获取。</div>
      <div class="row"><span class="k">订单金额</span><span class="v">{{ formatMoney(order?.totalAmount) }}</span></div>
      <div class="note">转账请备注团购单号{{ order?.orderNo ? `「${order.orderNo}」` : '' }}</div>
    </div>

    <div class="note">款项确认由运营在后台「订单管理 → 线下收款登记」完成；确认后才进入发放环节（名单导入 / 兑换码）。</div>

    <div class="dock">
      <div class="btnrow">
        <button class="btn-ghost" @click="nextStep">{{ order?.deliverMode === 2 ? '下一步：名单批量开卡' : '下一步：兑换码发放' }}</button>
        <button class="btn-primary" :disabled="submitting || isPaid" @click="onSubmitOrder">{{ isPaid ? '已提交并确认收款' : submitting ? '提交中…' : '提交团购单' }}</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.link {
  color: var(--yq-blue);
}
.mono {
  font-family: Consolas, Menlo, monospace;
  letter-spacing: 1px;
}
</style>
