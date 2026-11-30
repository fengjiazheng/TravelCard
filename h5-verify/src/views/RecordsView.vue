<script setup lang="ts">
// V5 当日记录与撤销：检票员只看本人；景区管理员默认看本景区全部（可切换）；仅 canCancel=true 显示撤销
import { computed, onMounted, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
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

function setAll(value: boolean): void {
  if (all.value === value) return
  all.value = value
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
      <input v-model="date" type="date" class="num" aria-label="日期" :max="todayStr()" @change="onDateChange" />
      <div v-if="admin" class="seg" role="group" aria-label="记录范围">
        <button type="button" :class="{ on: !all }" :aria-pressed="!all" @click="setAll(false)">只看本人</button>
        <button type="button" :class="{ on: all }" :aria-pressed="all" @click="setAll(true)">本景区全部</button>
      </div>
      <span v-else class="hint">仅显示本人经手记录</span>
    </div>

    <div v-if="loaded" class="nums">
      <div><b class="num">{{ summary.total }}</b><small>记录</small></div>
      <div><b class="num">{{ summary.valid }}</b><small>有效</small></div>
      <div><b class="num">{{ summary.cancelled }}</b><small>已撤销</small></div>
    </div>

    <div v-if="loading" class="skeleton" aria-label="加载中"><i /><i /><i /><i /></div>
    <div v-else-if="loaded && records.length === 0" class="empty">这一天还没有核销记录</div>
    <div v-for="r in records" :key="r.recordId" class="rec" :class="{ cancelled: r.status === 2 }">
      <div class="rec-main">
        <div class="rec-line1">
          <span class="rec-name">{{ holderText(r) || '—' }}</span>
          <span class="num rec-card">…{{ r.cardNoTail }}</span>
          <span class="tag" :class="r.status === 1 ? 'g' : 'r'">{{ recordStatusText(r.status) }}</span>
        </div>
        <div class="rec-line2">
          <span class="num">{{ formatDateTime(r.verifyTime) }}</span>
          <span>{{ verifyTypeText(r.verifyType) }}</span>
          <span v-if="r.operatorName">{{ r.operatorName }}</span>
        </div>
      </div>
      <div v-if="r.canCancel || r.status === 1" class="rec-action">
        <button v-if="r.canCancel" type="button" class="btn-sm" @click="askCancel(r)">撤销</button>
        <span v-else class="hint">超时</span>
      </div>
    </div>
    <p v-if="loaded && records.length > 0" class="hint">核销后 10 分钟内可撤销本人记录</p>

    <CancelSheet :show="sheetShow" :submitting="sheetSubmitting" @close="closeSheet" @confirm="onConfirmCancel" />
  </div>
</template>

<style scoped>
.rec {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 64px;
  margin-bottom: 8px;
  padding: 10px 16px;
  border: 1px solid var(--yq-line-2);
  border-radius: var(--radius);
  background: var(--yq-white);
}
.rec.cancelled .rec-main {
  color: var(--yq-text-3);
}
.rec-main {
  flex: 1;
  min-width: 0;
}
.rec-line1 {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  font-size: var(--fs-body);
}
.rec-name {
  font-weight: 600;
}
.rec.cancelled .rec-name {
  text-decoration: line-through;
}
.rec-card {
  color: var(--yq-text-2);
}
.rec-line2 {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 10px;
  margin-top: 2px;
  font-size: var(--fs-small);
  color: var(--yq-text-3);
}
.rec-action {
  flex: none;
  min-width: 56px;
  text-align: right;
}
</style>
