<script setup lang="ts">
// V6 统计（文档 4.2 V6）：今日 / 本月核销次数（GET /verify/stats）+ 失败提示对照表（4.5.7 静态文案，供培训与现场查询）
import { onMounted, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
import { fetchStats, type VerifyStats } from '../api/verify'
import { failCauseRows } from '../utils/verify-status'
import { apiErrorMessage } from '../utils/verify-status'
import { toast } from '../utils/feedback'

const stats = ref<VerifyStats | null>(null)
const loading = ref(false)
const rows = failCauseRows()

async function load(): Promise<void> {
  loading.value = true
  try {
    stats.value = await fetchStats()
  } catch (e) {
    toast(apiErrorMessage(e))
  } finally {
    loading.value = false
  }
}

onMounted(load)

defineExpose({ load })
</script>

<template>
  <div class="page">
    <PageHeader title="统计与异常" />

    <div class="kpi two">
      <div><b>{{ loading ? '…' : stats?.todayCount ?? '—' }}</b><small>今日核销</small></div>
      <div><b>{{ loading ? '…' : stats?.monthCount ?? '—' }}</b><small>本月核销</small></div>
    </div>

    <div class="card" style="margin-top: 10px">
      <div class="ttl">失败提示必须说清原因 + 下一步（{{ rows.length }} 种情形）</div>
      <table class="tbl">
        <thead><tr><th style="width: 30%">情形</th><th>给检票员的提示</th></tr></thead>
        <tbody>
          <tr v-for="r in rows" :key="r.code"><td>{{ r.cause }}<br /><span class="muted">{{ r.code }}</span></td><td>{{ r.text }}</td></tr>
          <tr><td>网络超时<br /><span class="muted">—</span></td><td>网络异常，请记录卡号后 4 位与时间</td></tr>
        </tbody>
      </table>
    </div>

    <div class="note">核销员 3 分钟内学会即可上岗；建议配一张 A4 大字图文手册贴在检票口。本页只显示次数，不含任何金额。</div>
  </div>
</template>
