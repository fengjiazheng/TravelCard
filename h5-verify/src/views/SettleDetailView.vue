<script setup lang="ts">
// V7 结算对账 · 结算单详情（文档 4.2 V7，仅景区管理员）：构成、明细分页、确认 / 提异议（仅「待确认」）、下载对账明细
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
const countText = computed(() => `${statement.value?.verifyCount ?? 0} 次 × ${formatMoney(statement.value?.unitPrice)}`)
const selectable = (item: SettleItem) => itemRecordId(item) !== null
const selectedCount = computed(() => selected.value.length)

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
  const ok = await confirmDialog('提交异议', `已勾选 ${selected.value.length} 条记录，提交后结算单变为「有异议」，运营将在 3 个工作日内复核。`, '提交异议')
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
  loading('正在生成文件…')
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
          <div>
            <div class="stmt-month">{{ statement.settleMonth }}</div>
            <div class="muted">{{ statement.merchantName || '' }} · 确认截止日 {{ statement.confirmDeadline || '—' }}</div>
          </div>
          <span class="tag" :class="statusClass">{{ statusText }}</span>
        </div>
        <div class="row"><span class="k">结算单价</span><span class="v">{{ formatMoney(statement.unitPrice) }} / 次</span></div>
        <div class="row"><span class="k">按次金额</span><span class="v">{{ formatMoney(statement.countAmount) }}<small v-if="statement.verifyCount" class="muted">（{{ countText }}）</small></span></div>
        <div class="row"><span class="k">红字冲减</span><span class="v">{{ formatMoney(statement.adjustAmount) }}</span></div>
        <div class="row"><span class="k">封顶核减</span><span class="v">{{ formatMoney(statement.capDeduction) }}<small class="muted">（单卡年度上限 ¥33.30）</small></span></div>
        <div class="row"><span class="k">应结金额</span><span class="v amount">{{ formatMoney(statement.payableAmount) }}</span></div>
        <div class="row"><span class="k">已撤销笔数</span><span class="v">{{ statement.cancelledCount ?? 0 }} 笔<small class="muted">（单独列示，不计入结算）</small></span></div>
      </div>

      <div class="note">
        出单 → 财务确认封顶核减 → 景区确认或提异议 → 异议复核重出单 → 付款。只有「待确认」状态可确认或提异议；10 日内未提异议视为确认。
      </div>

      <div class="card">
        <div class="items-head">
          <div class="ttl">明细<small class="muted">（共 {{ total }} 条）</small></div>
          <select v-model="itemType" class="type-select" :disabled="objectionMode" @change="changeType">
            <option value="">全部类型</option>
            <option :value="1">核销明细</option>
            <option :value="2">红字冲减</option>
            <option :value="3">封顶核减</option>
          </select>
        </div>

        <div v-if="objectionMode" class="objection-bar">
          勾选有异议的核销记录（已选 {{ selectedCount }} 条）
        </div>

        <div v-if="loadingItems" class="empty">加载中…</div>
        <table v-else class="tbl">
          <thead>
            <tr>
              <th v-if="objectionMode" style="width: 32px"></th>
              <th>时间</th><th>卡号后 4 位</th><th>持卡人</th><th>核销员</th><th>计入结算</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, idx) in items" :key="itemRecordId(item) ?? `row-${idx}`">
              <td v-if="objectionMode">
                <input v-if="selectable(item)" type="checkbox" :checked="selected.includes(itemRecordId(item) as number)" @change="toggle(item)" />
              </td>
              <td>{{ formatDateTime(item.verifyTime) }}</td>
              <td>{{ item.cardNoTail }}</td>
              <td>{{ holderText(item) || '—' }}</td>
              <td>{{ item.operatorName || '后台补录' }}</td>
              <td>{{ itemIncludedText(item) }}</td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loadingItems && items.length === 0" class="empty">暂无数据</div>

        <div v-if="totalPages > 1" class="pager">
          <button class="btn-sm ghost" :disabled="pageNo <= 1" @click="prev">上一页</button>
          <span>{{ pageNo }} / {{ totalPages }}</span>
          <button class="btn-sm ghost" :disabled="pageNo >= totalPages" @click="next">下一页</button>
        </div>
      </div>

      <div v-if="objectionMode" class="card">
        <div class="field">
          <label for="objection-reason">异议原因（5~200 字，必填）</label>
          <textarea id="objection-reason" v-model="reason" maxlength="200" placeholder="例如：11-25 下午两笔系统显示核销，现场无对应游客" />
          <div class="muted" style="text-align: right">{{ reason.trim().length }} / 200</div>
          <div v-if="reasonError" class="err">{{ reasonError }}</div>
        </div>
        <div class="btnrow">
          <button class="btn-ghost" :disabled="submitting" @click="cancelObjection">取消</button>
          <button class="btn-primary" :disabled="submitting" @click="submitObjection">{{ submitting ? '提交中…' : '提交异议' }}</button>
        </div>
      </div>

      <div v-else class="dock">
        <template v-if="canAct">
          <button class="btn-primary btn-big" :disabled="submitting" @click="onConfirm">确认结算单</button>
          <button class="btn-ghost" :disabled="submitting" @click="startObjection">提异议</button>
        </template>
        <button class="btn-ghost" :disabled="submitting" @click="onExport">下载对账明细</button>
      </div>
      <div style="height: 8px"></div>
    </template>
  </div>
</template>

<style scoped>
.stmt-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 6px;
}
.stmt-month {
  font-size: 22px;
  font-weight: 900;
  color: var(--yq-deep);
}
.amount {
  color: var(--yq-red);
  font-size: 20px;
}
.v small {
  display: block;
  font-weight: 400;
}
.items-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.type-select {
  min-height: 40px;
  font-size: 15px;
  border: 1px solid #cfd8e0;
  border-radius: 6px;
  padding: 0 8px;
  background: #fff;
}
.objection-bar {
  background: #fff7e6;
  border: 1px solid #ffd591;
  color: #874d00;
  border-radius: 6px;
  padding: 8px 10px;
  font-size: 14px;
  margin-bottom: 8px;
}
.tbl input[type='checkbox'] {
  width: 22px;
  height: 22px;
}
.pager {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
  font-size: 15px;
}
.btnrow {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
</style>
