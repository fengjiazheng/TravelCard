<script setup lang="ts">
// V7 结算对账（结算单详情，仅景区管理员）：构成五行、明细列表、确认 / 提异议（仅「待确认」）、下载对账明细
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import { confirmStatement, exportStatement, fetchStatement, fetchStatementItems, objectStatement, type SettleItem, type SettleStatement } from '../api/settle'
import { statementExportFilename } from '../utils/download'
import {
  apiErrorCode,
  apiErrorMessage,
  holderText,
  itemIncludedText,
  itemRecordId,
  isValidObjectionReason,
  itemTypeText,
  statementStatusTagClass,
  statementStatusText,
} from '../utils/verify-status'
import { formatDateTime, formatMoney } from '../utils/format'
import { uuid } from '../utils/uuid'
import { alertDialog, confirmDialog, loading, hideLoading, toast } from '../utils/feedback'

const route = useRoute()
const router = useRouter()

const PAGE_SIZE = 20

const statement = ref<SettleStatement | null>(null)
const items = ref<SettleItem[]>([])
const total = ref(0)
const pageNo = ref(1)
const itemType = ref<number | ''>('')
const loadingItems = ref(false)
const submitting = ref(false)

const objectionMode = ref(false)
const selected = ref<number[]>([])
const reason = ref('')
const reasonError = ref('')

const statementId = computed(() => Number(route.params.id))
const canAct = computed(() => statement.value?.status === 1)
const statusText = computed(() => statementStatusText(statement.value?.status, statement.value?.statusName))
const statusClass = computed(() => statementStatusTagClass(statement.value?.status))
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))
/** 按次金额怎么来的：次数 × 单价 */
const countText = computed(() => `${statement.value?.verifyCount ?? 0} 次 × ${formatMoney(statement.value?.unitPrice)}`)
const selectable = (item: SettleItem) => itemRecordId(item) !== null
const selectedCount = computed(() => selected.value.length)
/** 明细行右侧的「计入结算」标签：是 → 绿，否 → 红，封顶核减行没有 */
function includedClass(item: SettleItem): string {
  const t = itemIncludedText(item)
  return t === '是' ? 'g' : t === '否' ? 'r' : ''
}
function includedLabel(item: SettleItem): string {
  const t = itemIncludedText(item)
  return t === '是' ? '计入结算' : t === '否' ? '不计入结算' : ''
}

async function loadStatement(): Promise<void> {
  try {
    statement.value = await fetchStatement(statementId.value)
  } catch (e) {
    if (apiErrorCode(e) === 2002) {
      toast(apiErrorMessage(e) || '无权限')
      router.back()
    } else {
      toast(apiErrorMessage(e))
    }
  }
}

async function loadItems(): Promise<void> {
  loadingItems.value = true
  try {
    const page = await fetchStatementItems(statementId.value, {
      pageNo: pageNo.value,
      pageSize: PAGE_SIZE,
      itemType: itemType.value === '' ? null : Number(itemType.value),
    })
    items.value = page?.list ?? []
    total.value = page?.total ?? 0
  } catch (e) {
    toast(apiErrorMessage(e))
  } finally {
    loadingItems.value = false
  }
}

function changeType(): void {
  pageNo.value = 1
  loadItems()
}

function prev(): void {
  if (pageNo.value <= 1) return
  pageNo.value -= 1
  loadItems()
}

function next(): void {
  if (pageNo.value >= totalPages.value) return
  pageNo.value += 1
  loadItems()
}

function reload(): void {
  loadStatement()
  loadItems()
}

// ---- 确认 ----
async function onConfirm(): Promise<void> {
  if (!canAct.value || submitting.value) return
  const ok = await confirmDialog('确认结算单', `确认后不可再提异议。${statement.value?.settleMonth ?? ''} 应结 ${formatMoney(statement.value?.payableAmount)}。`, '确认结算单')
  if (!ok) return
  submitting.value = true
  try {
    await confirmStatement(statementId.value, uuid())
    toast('结算单已确认')
    reload()
  } catch (e) {
    handleActError(e)
  } finally {
    submitting.value = false
  }
}

// ---- 提异议 ----
function startObjection(): void {
  objectionMode.value = true
  selected.value = []
  reason.value = ''
  reasonError.value = ''
  pageNo.value = 1
  if (itemType.value !== 1) {
    itemType.value = 1
    loadItems()
  }
}

function cancelObjection(): void {
  objectionMode.value = false
  selected.value = []
  reason.value = ''
  reasonError.value = ''
}

function toggle(item: SettleItem): void {
  const id = itemRecordId(item)
  if (id === null) return
  selected.value = selected.value.includes(id) ? selected.value.filter((x) => x !== id) : [...selected.value, id]
}

async function submitObjection(): Promise<void> {
  if (submitting.value) return
  reasonError.value = ''
  if (selected.value.length === 0) {
    reasonError.value = '请至少勾选 1 条异议记录'
    return
  }
  if (!isValidObjectionReason(reason.value)) {
    reasonError.value = '异议原因须为 5~200 字'
    return
  }
  const ok = await confirmDialog('提交异议', `已勾选 ${selected.value.length} 条记录，提交后结算单变为「有异议」，运营 3 个工作日内复核。`, '提交异议')
  if (!ok) return
  submitting.value = true
  try {
    await objectStatement(statementId.value, { recordIds: selected.value, reason: reason.value.trim(), requestId: uuid() })
    cancelObjection()
    alertDialog('异议已提交', '运营将在 3 个工作日内复核，重出单后请在 5 日内再确认。', '知道了')
    reload()
  } catch (e) {
    handleActError(e)
  } finally {
    submitting.value = false
  }
}

// ---- 导出 ----
async function onExport(): Promise<void> {
  if (submitting.value) return
  submitting.value = true
  loading('正在生成文件')
  try {
    const filename = statementExportFilename({
      merchantName: statement.value?.merchantName,
      settleMonth: statement.value?.settleMonth,
      version: statement.value?.version,
    })
    await exportStatement(statementId.value, filename)
  } catch (e) {
    toast(apiErrorMessage(e))
  } finally {
    hideLoading()
    submitting.value = false
  }
}

function handleActError(e: unknown): void {
  const code = apiErrorCode(e)
  if (code === 7001) {
    toast('已逾期，系统已视为确认')
    reload()
  } else if (code === 7002) {
    toast(apiErrorMessage(e))
    reload()
  } else {
    toast(apiErrorMessage(e))
  }
}

onMounted(() => {
  loadStatement()
  loadItems()
})

defineExpose({ onConfirm, startObjection, submitObjection, onExport, toggle })
</script>

<template>
  <div class="page">
    <PageHeader title="结算单明细" />

    <template v-if="statement">
      <div class="card">
        <div class="stmt-head">
          <h1 class="stmt-month num">{{ statement.settleMonth }}</h1>
          <span class="tag" :class="statusClass">{{ statusText }}</span>
        </div>
        <div class="row"><span class="k">结算单价</span><span class="v num">{{ formatMoney(statement.unitPrice) }} / 次</span></div>
        <div class="row">
          <span class="k">按次金额</span>
          <span class="v num">{{ formatMoney(statement.countAmount) }}<small v-if="statement.verifyCount" class="num">{{ countText }}</small></span>
        </div>
        <div class="row"><span class="k">红字冲减</span><span class="v num">{{ formatMoney(statement.adjustAmount) }}</span></div>
        <div class="row"><span class="k">封顶核减</span><span class="v num">{{ formatMoney(statement.capDeduction) }}</span></div>
        <div class="row"><span class="k">应结金额</span><span class="v amount num">{{ formatMoney(statement.payableAmount) }}</span></div>
        <p class="hint stmt-note">已撤销 <span class="num">{{ statement.cancelledCount ?? 0 }}</span> 笔，不计入结算</p>
        <p class="hint stmt-note">确认截止 <span class="num">{{ statement.confirmDeadline || '—' }}</span></p>
      </div>

      <div class="card">
        <div class="items-head">
          <h2>明细<span class="hint items-count">共 {{ total }} 条</span></h2>
          <select v-model="itemType" class="type-select" aria-label="明细类型" :disabled="objectionMode" @change="changeType">
            <option value="">全部类型</option>
            <option :value="1">核销明细</option>
            <option :value="2">红字冲减</option>
            <option :value="3">封顶核减</option>
          </select>
        </div>

        <div v-if="objectionMode" class="objection-bar">勾选有异议的核销记录（已选 {{ selectedCount }} 条）</div>

        <div v-if="loadingItems" class="skeleton" aria-label="加载中"><i /><i /><i /></div>
        <template v-else>
          <div v-for="(item, idx) in items" :key="itemRecordId(item) ?? `row-${idx}`" class="item">
            <input
              v-if="objectionMode && selectable(item)"
              type="checkbox"
              :checked="selected.includes(itemRecordId(item) as number)"
              :aria-label="`勾选 ${holderText(item) || ''} 的记录`"
              @change="toggle(item)"
            />
            <span v-else-if="objectionMode" class="item-gap" aria-hidden="true"></span>
            <div class="item-main">
              <div class="item-line1">
                <span>{{ holderText(item) || '—' }}</span>
                <span class="num item-card">…{{ item.cardNoTail }}</span>
                <span v-if="includedLabel(item)" class="tag" :class="includedClass(item)">{{ includedLabel(item) }}</span>
              </div>
              <div class="item-line2">
                <span class="num">{{ formatDateTime(item.verifyTime) }}</span>
                <span>{{ item.operatorName || '后台补录' }}</span>
                <span>{{ itemTypeText(item.itemType) }}</span>
              </div>
            </div>
          </div>
          <div v-if="items.length === 0" class="empty">没有明细</div>
        </template>

        <div v-if="totalPages > 1" class="pager">
          <button type="button" class="btn-sm" :disabled="pageNo <= 1" @click="prev">上一页</button>
          <span class="num">{{ pageNo }} / {{ totalPages }}</span>
          <button type="button" class="btn-sm" :disabled="pageNo >= totalPages" @click="next">下一页</button>
        </div>
      </div>

      <div v-if="objectionMode" class="card">
        <div class="field">
          <label for="objection-reason">异议原因</label>
          <textarea id="objection-reason" v-model="reason" maxlength="200" placeholder="5~200 字，如：11-25 下午两笔系统显示核销，现场无对应游客" />
          <div class="rule num count">{{ reason.trim().length }} / 200</div>
          <div v-if="reasonError" class="err" role="alert">{{ reasonError }}</div>
        </div>
        <div class="btnrow">
          <button type="button" class="btn-ghost" :disabled="submitting" @click="cancelObjection">取消</button>
          <button type="button" class="btn-primary" :disabled="submitting" @click="submitObjection">{{ submitting ? '提交中' : '提交异议' }}</button>
        </div>
      </div>

      <div v-else class="dock">
        <template v-if="canAct">
          <button type="button" class="btn-primary btn-big" :disabled="submitting" @click="onConfirm">确认结算单</button>
          <button type="button" class="btn-ghost" :disabled="submitting" @click="startObjection">提异议</button>
        </template>
        <button type="button" class="btn-ghost" :disabled="submitting" @click="onExport">下载对账明细</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.stmt-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 12px 0 4px;
}
.stmt-month {
  margin: 0;
  font-size: var(--fs-h1);
  font-weight: 600;
  line-height: 1.3;
}
.amount {
  font-size: var(--fs-h2);
}
.stmt-note {
  margin: 10px 0;
}
.items-count {
  margin-left: 8px;
  font-weight: 400;
}
.item-gap {
  flex: none;
  width: 24px;
}
.item-card {
  font-weight: 400;
  color: var(--yq-text-2);
}
.count {
  text-align: right;
}
</style>
