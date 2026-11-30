<script setup lang="ts">
// V6 统计与异常：今日 / 本月核销次数（GET /verify/stats）+「核销失败怎么办」清单（4.5.7 静态文案，现场查询用）
import { onMounted, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
import { fetchStats, type VerifyStats } from '../api/verify'
import { failCauseRows, NETWORK_MESSAGE } from '../utils/verify-status'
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

    <div class="nums two big">
      <div><b class="num">{{ loading ? '…' : stats?.todayCount ?? '—' }}</b><small>今日核销</small></div>
      <div><b class="num">{{ loading ? '…' : stats?.monthCount ?? '—' }}</b><small>本月核销</small></div>
    </div>

    <div class="card">
      <h2>核销失败怎么办</h2>
      <ul class="causes">
        <li v-for="r in rows" :key="r.code"><span class="c">{{ r.cause }}</span><span class="t">{{ r.text }}</span></li>
        <li><span class="c">网络超时</span><span class="t">{{ NETWORK_MESSAGE }}</span></li>
      </ul>
    </div>
  </div>
</template>
