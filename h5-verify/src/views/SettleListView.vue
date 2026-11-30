<script setup lang="ts">
// V7 结算对账（结算单列表，仅景区管理员）：月份 + 状态、应结金额、有效核销次数、确认截止日
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import { fetchStatements, type SettleStatement } from '../api/settle'
import { apiErrorCode, apiErrorMessage, statementStatusTagClass, statementStatusText } from '../utils/verify-status'
import { formatMoney } from '../utils/format'
import { toast } from '../utils/feedback'

const router = useRouter()

const statements = ref<SettleStatement[]>([])
const loading = ref(false)
const loaded = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    const list = await fetchStatements()
    statements.value = Array.isArray(list) ? list : []
    loaded.value = true
  } catch (e) {
    if (apiErrorCode(e) === 2002) {
      toast(apiErrorMessage(e) || '无权限')
      router.back()
    } else {
      toast(apiErrorMessage(e))
    }
  } finally {
    loading.value = false
  }
}

function open(s: SettleStatement): void {
  router.push(`/settle/${s.id}`)
}

onMounted(load)

defineExpose({ load })
</script>

<template>
  <div class="page">
    <PageHeader title="结算对账" />
    <p class="lead">每月 2 日出单，10 日内确认或提异议</p>

    <div v-if="loading" class="skeleton" aria-label="加载中"><i /><i /></div>
    <div v-else-if="loaded && statements.length === 0" class="empty">还没有结算单</div>
    <button v-for="s in statements" :key="s.id" type="button" class="stmt" @click="open(s)">
      <div class="stmt-head">
        <span class="stmt-month num">{{ s.settleMonth }}</span>
        <span class="tag" :class="statementStatusTagClass(s.status)">{{ statementStatusText(s.status, s.statusName) }}</span>
      </div>
      <div class="stmt-amount num">{{ formatMoney(s.payableAmount) }}</div>
      <div class="stmt-meta">
        <span>有效核销 <b class="num">{{ s.verifyCount ?? '—' }}</b> 次</span>
        <span>确认截止 <span class="num">{{ s.confirmDeadline || '—' }}</span></span>
      </div>
    </button>
  </div>
</template>
