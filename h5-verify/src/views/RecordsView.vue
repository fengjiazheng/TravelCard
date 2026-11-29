<script setup lang="ts">
// V5 当日记录与撤销（文档 4.2 V5）：检票员只看本人；景区管理员默认看本景区全部（可切换）；仅 canCancel=true 显示撤销
import { computed, onMounted, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
import AvatarName from '../components/AvatarName.vue'
import CancelSheet from '../components/CancelSheet.vue'
import { cancelRecord, fetchRecords, type CancelReason, type VerifyRecord } from '../api/verify'
import { isAdmin } from '../utils/session'
import { apiErrorCode, apiErrorMessage, holderText, recordStatusText, todayStr, verifyTypeText } from '../utils/verify-status'
import { uuid } from '../utils/uuid'
import { toast } from '../utils/feedback'
import { formatDateTime } from '../utils/format'

const date = ref(todayStr())
const all = ref(isAdmin())
const admin = isAdmin()
const records = ref<VerifyRecord[]>([])
const loading = ref(false)
const loaded = ref(false)

const sheetShow = ref(false)
const sheetSubmitting = ref(false)
const target = ref<VerifyRecord | null>(null)

const summary = computed(() => {
  const valid = records.value.filter((r) => r.status === 1).length
  const cancelled = records.value.filter((r) => r.status === 2).length
  return { valid, cancelled, total: records.value.length }
})

async function load(): Promise<void> {
  loading.value = true
  try {
    records.value = await fetchRecords({ date: date.value, all: admin ? all.value : false })
    loaded.value = true
  } catch (e) {
    toast(apiErrorMessage(e))
  } finally {
    loading.value = false
  }
}

function onDateChange(): void {
  load()
}

function toggleAll(): void {
  all.value = !all.value
  load()
}

function askCancel(r: VerifyRecord): void {
  target.value = r
  sheetShow.value = true
}

function closeSheet(): void {
  sheetShow.value = false
  target.value = null
}

async function onConfirmCancel(payload: { reason: CancelReason; remark: string }): Promise<void> {
  const r = target.value
  if (!r || sheetSubmitting.value) return
  sheetSubmitting.value = true
  try {
    await cancelRecord(r.recordId, { reason: payload.reason, remark: payload.remark || undefined, requestId: uuid() })
    toast('已撤销该笔核销')
    closeSheet()
    await load()
  } catch (e) {
    const code = apiErrorCode(e)
    if (code === 1001) toast(/分钟|本人/.test(apiErrorMessage(e)) ? apiErrorMessage(e) : '已超过 10 分钟，请联系运营处理')
    else toast(apiErrorMessage(e))
  } finally {
    sheetSubmitting.value = false
  }
}

onMounted(load)

defineExpose({ load, askCancel, onConfirmCancel })
</script>

<template>
  <div class="page">
    <PageHeader title="当日记录" />

    <div class="toolbar">
      <input v-model="date" type="date" :max="todayStr()" @change="onDateChange" />
      <button v-if="admin" class="btn-sm ghost" type="button" @click="toggleAll">
        {{ all ? '本景区全部 · 切换为只看本人' : '只看本人 · 切换为本景区全部' }}
      </button>
      <span v-else class="muted">仅显示本人经手记录</span>
    </div>

    <div v-if="loaded" class="card summary">
      <div><b>{{ summary.total }}</b><small>记录</small></div>
      <div><b>{{ summary.valid }}</b><small>有效</small></div>
      <div><b>{{ summary.cancelled }}</b><small>已撤销</small></div>
    </div>

    <div v-if="loading" class="empty">加载中…</div>
    <div v-else-if="records.length === 0" class="empty">暂无数据</div>
    <div v-for="r in records" :key="r.recordId" class="card rec" :class="{ cancelled: r.status === 2 }">
      <AvatarName :name="holderText(r)" />
      <div class="rec-main">
        <div class="rec-title">
          <span class="rec-name">{{ holderText(r) || '—' }}</span>
          <span class="muted">卡号后 4 位 {{ r.cardNoTail }}</span>
          <span class="tag" :class="r.status === 1 ? 'g' : 'r'">{{ recordStatusText(r.status) }}</span>
        </div>
        <div class="rec-sub">
          {{ formatDateTime(r.verifyTime) }} · {{ verifyTypeText(r.verifyType) }}
          <span v-if="r.operatorName"> · {{ r.operatorName }}</span>
        </div>
      </div>
      <div class="rec-action">
        <button v-if="r.canCancel" class="btn-sm ghost" type="button" @click="askCancel(r)">撤销</button>
        <span v-else-if="r.status === 1" class="muted">超时</span>
      </div>
    </div>

    <div class="note">仅允许核销后 <strong>10 分钟内</strong>撤销本人记录；须填原因（误扫 / 游客未入园 / 设备故障）；撤销记录不删除、不计入结算。超过 10 分钟的纠错由运营在后台逐笔复核。</div>

    <CancelSheet :show="sheetShow" :submitting="sheetSubmitting" @close="closeSheet" @confirm="onConfirmCancel" />
  </div>
</template>

<style scoped>
.summary {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  text-align: center;
  padding: 8px 6px;
}
.summary b {
  display: block;
  font-size: 24px;
  color: var(--yq-deep);
}
.summary small {
  font-size: 12px;
  color: var(--yq-muted);
}
.rec {
  display: flex;
  align-items: center;
  gap: 10px;
}
.rec.cancelled {
  opacity: 0.65;
}
.rec-main {
  flex: 1;
  min-width: 0;
}
.rec-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rec-name {
  font-size: 17px;
  font-weight: 800;
}
.rec-sub {
  font-size: 13px;
  color: #546e7a;
  margin-top: 2px;
}
.rec-action {
  flex: none;
  min-width: 56px;
  text-align: right;
}
</style>
