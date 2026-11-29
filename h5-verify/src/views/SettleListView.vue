<script setup lang="ts">
// V7 结算对账 · 结算单列表（文档 4.2 V7，仅景区管理员）：月份、有效核销次数、应结金额、状态、确认截止日
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import { fetchStatements, type SettleStatement } from '../api/settle'
import { loginInfo } from '../utils/session'
import { apiErrorCode, apiErrorMessage, statementStatusTagClass, statementStatusText } from '../utils/verify-status'
import { formatMoney } from '../utils/format'
import { toast } from '../utils/feedback'

const router = useRouter()
const merchantName = computed(() => loginInfo().merchantName || '本景区')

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
    <div class="note" style="margin-top: 0">{{ merchantName }} · 每月 2 日出单，10 日前确认或提异议；10 日内未提异议视为确认。确认后 15 个工作日内付款。</div>

    <div v-if="loading" class="empty">加载中…</div>
    <div v-else-if="loaded && statements.length === 0" class="empty">暂无数据</div>
    <div v-for="s in statements" :key="s.id" class="card stmt" @click="open(s)">
      <div class="stmt-head">
        <div>
          <div class="stmt-month">{{ s.settleMonth }}</div>
          <div class="muted">有效核销 {{ s.verifyCount ?? '—' }} 次</div>
        </div>
        <div class="stmt-right">
          <div class="stmt-amount">{{ formatMoney(s.payableAmount) }}</div>
          <span class="tag" :class="statementStatusTagClass(s.status)">{{ statementStatusText(s.status, s.statusName) }}</span>
        </div>
      </div>
      <div class="stmt-foot">
        <span>确认截止日 {{ s.confirmDeadline || '—' }}</span>
        <span class="link">查看明细 ›</span>
      </div>
    </div>

    <div class="note">导出文件带「内部」水印；不含完整身份证号与手机号，卡号只显示后 4 位。</div>
  </div>
</template>

<style scoped>
.stmt {
  cursor: pointer;
}
.stmt:active {
  background: #eef3f8;
}
.stmt-head {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  align-items: flex-start;
}
.stmt-month {
  font-size: 20px;
  font-weight: 900;
  color: var(--yq-deep);
}
.stmt-right {
  text-align: right;
}
.stmt-amount {
  font-size: 20px;
  font-weight: 900;
  margin-bottom: 4px;
}
.stmt-foot {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  color: var(--yq-muted);
  margin-top: 8px;
  border-top: 1px dashed #e4eaf0;
  padding-top: 8px;
}
.link {
  color: var(--yq-blue);
  font-weight: 700;
}
</style>
