<script setup lang="ts">
// G3 名单导入（模式 B，文档 4.3 G3 / 5.3）：模板下载（CSV 兜底）、xlsx 上传 → #46、导入结果与错误行
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import FilePicker from '../components/FilePicker.vue'
import { fetchOrder, type ChannelOrder } from '../api/order'
import { importRoster, type ImportResult } from '../api/upload'
import { rosterTemplateCsv, saveBlob } from '../utils/download'
import { apiErrorMessage } from '../utils/errors'
import { confirmDialog, loading, hideLoading, toast } from '../utils/feedback'

const route = useRoute()
const router = useRouter()
const orderId = computed(() => Number(route.params.id))

const order = ref<ChannelOrder | null>(null)
const importing = ref(false)
const result = ref<ImportResult | null>(null)
const error = ref('')

/** 模板下载：不能加依赖也放不了二进制 xlsx，用带 UTF-8 BOM 的 CSV 兜底（正式 xlsx 模板需主控提供静态文件） */
function downloadTemplate(): void {
  saveBlob(new Blob([rosterTemplateCsv()], { type: 'text/csv;charset=utf-8' }), '名单导入模板.csv')
  toast('模板已下载（CSV，可用 Excel 打开后另存为 xlsx）')
}

async function onFile(file: File): Promise<void> {
  if (importing.value) return
  if (!paid.value) {
    toast('该团购单尚未确认收款，暂不能导入名单')
    return
  }
  const ok = await confirmDialog('开始导入', '逐行独立事务、部分成功不整批回滚；校验通过的行直接开卡并实名。确认导入？', '导入')
  if (!ok) return
  importing.value = true
  error.value = ''
  loading('导入中…')
  try {
    result.value = await importRoster(orderId.value, file)
    hideLoading()
    toast(`导入完成：成功 ${result.value?.success ?? 0} / ${result.value?.total ?? 0}`)
  } catch (e) {
    // 1001（未付款确认 / 文件格式不符）直接展示 msg
    error.value = apiErrorMessage(e)
  } finally {
    hideLoading()
    importing.value = false
  }
}

function onError(message: string): void {
  error.value = message
}

function openErrorFile(): void {
  if (result.value?.errorFileUrl) window.open(result.value.errorFileUrl, '_blank')
}

function nextStep(): void {
  router.push(`/orders/${orderId.value}/progress`)
}

function switchToCodes(): void {
  toast('发放模式在团购单创建时已确定，如需改用兑换码请联系运营')
}

const paid = computed(() => order.value?.status === 2)

async function load(): Promise<void> {
  try {
    order.value = await fetchOrder(orderId.value)
  } catch (e) {
    toast(apiErrorMessage(e, '团购单加载失败'))
  }
}

onMounted(load)

defineExpose({ downloadTemplate, onFile, result, order })
</script>

<template>
  <div class="page">
    <PageHeader title="名单导入" />
    <StepBar :current="3" mode="模式 B" />

    <div class="note g"><strong>模式 B · 批量开卡：</strong>名单规范、人数少时使用；校验通过的行直接开卡并实名，职工用手机号登录即见卡，有效期自「开卡日」起算 365 天。</div>

    <div v-if="order && !paid" class="note r">该团购单尚未确认收款，暂不能导入名单（款项由运营在后台确认后进入执行中）。</div>

    <div class="card">
      <div class="ttl">① Excel 模板</div>
      <div class="muted">列：姓名 / 手机号 / 身份证号（首行表头，一行一人，单次 ≤ 5,000 行）</div>
      <button type="button" class="btn-sm ghost" style="margin-top: 6px" @click="downloadTemplate">下载模板</button>
    </div>

    <div class="card">
      <div class="ttl">② 上传名单</div>
      <FilePicker accept=".xlsx,.xls" :max-size="5 * 1024 * 1024" text="选择 xlsx 文件" hint="xlsx，≤ 5MB；行数由服务端校验（≤ 5,000 行）" :disabled="importing || !paid" @file="onFile" @error="onError" />
      <div v-if="error" class="form-error">{{ error }}</div>
    </div>

    <div v-if="result" class="card">
      <div class="ttl">③ 导入结果</div>
      <div class="kpi">
        <div><b>{{ result.total ?? '—' }}</b><small>总行数</small></div>
        <div><b class="text-ok">{{ result.success ?? '—' }}</b><small>成功开卡</small></div>
        <div><b class="text-danger">{{ result.failed ?? '—' }}</b><small>错误行</small></div>
        <div><b>{{ result.errors?.length ?? 0 }}</b><small>错误示例</small></div>
      </div>
      <table v-if="result.errors?.length" class="tbl" style="margin-top: 8px">
        <thead><tr><th>行</th><th>原因</th><th>值（脱敏）</th></tr></thead>
        <tbody>
          <tr v-for="(e, i) in result.errors.slice(0, 20)" :key="i"><td>{{ e.row }}</td><td>{{ e.reason }}</td><td>{{ e.value }}</td></tr>
        </tbody>
      </table>
      <button v-if="result?.errorFileUrl" type="button" class="btn-ghost" style="margin-top: 8px" @click="openErrorFile">只下载错误行（修正后重传）</button>
      <div v-if="result?.errorFileUrl" class="muted" style="margin-top: 4px; word-break: break-all">{{ result.errorFileUrl }}</div>
    </div>

    <div class="note">能开的先开，失败行单独返回、不整批回滚。同一行重传按「姓名 + 证件号 + 团购单」去重，已成功的行跳过。</div>

    <div class="dock">
      <div class="btnrow">
        <button class="btn-ghost" @click="switchToCodes">改用兑换码</button>
        <button class="btn-primary" @click="nextStep">下一步：进度对账</button>
      </div>
    </div>
  </div>
</template>
