<script setup lang="ts">
// B1 工作台：#50 GET /admin/dashboard?month= 。待办是主角：每行有名字、数量、「去处理」直达对应页面。
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { fetchDashboard, type ChannelProgress, type DashboardData, type DashboardTodo } from '../api/dashboard'
import { formatMonth } from '../utils/date'
import { formatMoney } from '../utils/format'
import { formatCount, channelTypeText } from '../utils/trade'
import { showApiError } from '../utils/feedback'

const router = useRouter()
const month = ref(formatMonth())
const loading = ref(false)
const data = ref<DashboardData | null>(null)

const kpi = computed(() => data.value?.kpi ?? {})
const channelProgress = computed<ChannelProgress[]>(() => data.value?.channelProgress ?? [])
/** 「2026-11」在正文字体里连字符几乎看不见，写成「2026 年 11 月」 */
const monthLabel = computed(() => month.value.replace('-', ' 年 ') + ' 月')
const merchantRank = computed(() => data.value?.merchantRank ?? [])

/** 后端 #50 待办项的真实形状：{type, title, count, link}（前端 DashboardTodo 类型按文档写成 key/label，这里两者都兼容） */
type TodoTone = 'warning' | 'danger' | 'info'
interface TodoRow {
  key: string
  name: string
  count: number
  tone: TodoTone
  target: { path: string; query: Record<string, string> } | null
}

/** 按 type 兜底：名字与去向以接口为准，接口缺 title / link 时用这张表 */
const TODO_FALLBACK: Record<string, { name: string; path: string; query: Record<string, string>; tone: TodoTone }> = {
  student_verify: { name: '待审学生证', path: '/holders/verify', query: { verifyStatus: '0' }, tone: 'warning' },
  abnormal_holder: { name: '异常实名待处理', path: '/holders/verify', query: { tab: 'abnormal' }, tone: 'danger' },
  paid_not_opened: { name: '已支付未开卡', path: '/orders', query: { todo: 'paid-not-opened' }, tone: 'warning' },
  cap_confirm: { name: '待财务确认核减的结算单', path: '/settle', query: { status: '0' }, tone: 'warning' },
  objection: { name: '有异议待复核', path: '/settle', query: { status: '4' }, tone: 'danger' },
}

/** '/orders?todo=paid-not-opened' → { path, query } */
function parseLink(link: string | undefined | null): { path: string; query: Record<string, string> } | null {
  if (!link) return null
  const i = link.indexOf('?')
  const path = i >= 0 ? link.slice(0, i) : link
  const query: Record<string, string> = {}
  if (i >= 0) new URLSearchParams(link.slice(i + 1)).forEach((v, k) => (query[k] = v))
  return path ? { path, query } : null
}

const todos = computed<TodoRow[]>(() =>
  (data.value?.todos ?? []).map((t: DashboardTodo & { type?: string; title?: string; link?: string }) => {
    const key = String(t.type ?? t.key ?? '')
    const fb = TODO_FALLBACK[key]
    const target = parseLink(t.link) ?? (t.path ? { path: t.path, query: t.query ?? {} } : null) ?? (fb ? { path: fb.path, query: fb.query } : null)
    return {
      key,
      name: t.title || t.label || fb?.name || '待办',
      count: Number(t.count ?? 0),
      tone: fb?.tone ?? 'info',
      target,
    }
  }),
)

/** 后端 verifyRate 是百分数（12.50 表示 12.5%） */
function formatPercent(v: number | string | null | undefined): string {
  if (v === null || v === undefined || v === '') return '—'
  const n = Number(v)
  return Number.isFinite(n) ? `${n.toFixed(1)}%` : '—'
}

function progressOf(row: ChannelProgress): number {
  const target = Number(row.target ?? 0)
  const actual = Number(row.actual ?? 0)
  if (!target) return 0
  return Math.min(100, Math.round((actual / target) * 1000) / 10)
}

function channelName(row: ChannelProgress): string {
  return row.channelName || channelTypeText(row.channelType)
}

function goTodo(row: TodoRow): void {
  if (!row.target) return
  router.push(row.target)
}

async function load(): Promise<void> {
  loading.value = true
  try {
    data.value = await fetchDashboard(month.value)
  } catch (e) {
    showApiError(e, '工作台数据加载失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

defineExpose({ load, goTodo, todos })
</script>

<template>
  <div class="page" v-loading="loading">
    <div class="page-tools">
      <el-date-picker v-model="month" type="month" value-format="YYYY-MM" format="YYYY-MM" placeholder="选择月份" style="width: 130px" @change="load" />
    </div>

    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">待办</h2>
        <span class="panel-note">共 {{ todos.reduce((s, t) => s + t.count, 0) }} 项</span>
      </div>
      <ul v-if="todos.length" class="todo-list">
        <li v-for="t in todos" :key="t.key" class="todo-row" :class="{ 'is-empty': t.count === 0 }">
          <div class="todo-name" :class="{ 'is-empty': t.count === 0 }">
            <span class="status-dot" :class="`tone-${t.tone}`" aria-hidden="true" />
            {{ t.name }}
          </div>
          <span class="todo-count num">{{ formatCount(t.count) }}</span>
          <el-button v-if="t.target && t.count > 0" class="todo-go" @click="goTodo(t)">去处理</el-button>
          <span v-else />
        </li>
      </ul>
      <div v-else class="empty">暂无待办</div>
    </section>

    <section class="panel kpi-bar">
      <div class="kpi">
        <div class="kpi-value num">{{ formatCount(kpi.soldCards) }}</div>
        <div class="kpi-label">累计售卡</div>
      </div>
      <div class="kpi">
        <div class="kpi-value num">{{ formatPercent(kpi.verifyRate) }}</div>
        <div class="kpi-label">
          核销率
          <el-tooltip content="有核销记录的卡 ÷ 累计售卡" placement="top">
            <button type="button" class="hint-btn" aria-label="核销率怎么算">?</button>
          </el-tooltip>
        </div>
      </div>
      <div class="kpi">
        <div class="kpi-value num">{{ formatCount(kpi.monthVerify) }}</div>
        <div class="kpi-label">本月核销</div>
      </div>
      <div class="kpi">
        <div class="kpi-value num">{{ formatCount(kpi.pendingStatements) }}</div>
        <div class="kpi-label">
          待出结算单
          <el-tooltip content="本月有核销但还没出结算单的景区" placement="top">
            <button type="button" class="hint-btn" aria-label="待出结算单是什么">?</button>
          </el-tooltip>
        </div>
      </div>
    </section>

    <div class="two-col">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">渠道进度</h2>
          <span class="panel-note">{{ monthLabel }}</span>
        </div>
        <div v-if="channelProgress.length === 0" class="empty">这个月还没有渠道数据</div>
        <div v-else class="progress-list">
          <div v-for="row in channelProgress" :key="row.channelType ?? channelName(row)" class="progress-row">
            <span class="progress-name">{{ channelName(row) }}</span>
            <el-progress :percentage="progressOf(row)" :stroke-width="4" :show-text="false" color="var(--yq-ink)" />
            <span class="progress-nums">
              <span class="num">{{ formatCount(row.actual) }}</span> / <span class="num">{{ formatCount(row.target) }}</span>
              <span class="pct num">{{ progressOf(row) }}%</span>
            </span>
          </div>
        </div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">景区核销排行</h2>
        </div>
        <el-table :data="merchantRank" empty-text="本月还没有核销">
          <el-table-column prop="merchantName" label="景区" min-width="110" />
          <el-table-column label="档位" width="56">
            <template #default="{ row }">{{ row.tier || '—' }}</template>
          </el-table-column>
          <el-table-column label="有效核销" width="90" align="right">
            <template #default="{ row }"><span class="num">{{ formatCount(row.verifyCount) }}</span></template>
          </el-table-column>
          <el-table-column label="单价" width="84" align="right">
            <template #default="{ row }"><span class="num">{{ row.unitPrice ? formatMoney(row.unitPrice) : '—' }}</span></template>
          </el-table-column>
          <el-table-column label="按次金额" width="104" align="right">
            <template #default="{ row }"><span class="num">{{ formatMoney(row.countAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="封顶核减" width="104" align="right">
            <template #default="{ row }"><span class="num">{{ row.capDeduction && Number(row.capDeduction) !== 0 ? formatMoney(row.capDeduction) : '—' }}</span></template>
          </el-table-column>
          <el-table-column label="应结金额" width="116" align="right">
            <template #default="{ row }"><b class="num">{{ formatMoney(row.payableAmount) }}</b></template>
          </el-table-column>
        </el-table>
      </section>
    </div>
  </div>
</template>

<style scoped>
.empty {
  padding: 24px 0;
  text-align: center;
  font-size: var(--fs-body);
  color: var(--yq-text-3);
}
</style>
