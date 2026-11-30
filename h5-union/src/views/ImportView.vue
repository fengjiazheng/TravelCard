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
  toast('模板已下载，用 Excel 打开后另存为 xlsx')
}

async function onFile(file: File): Promise<void> {
  if (importing.value) return
  if (!paid.value) {
    toast('运营确认收款后才能导入名单')
    return
  }
  const ok = await confirmDialog('开始导入', '通过的行会直接开卡并实名。确认导入？', '导入')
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

    <!-- 没确认收款：只说一句 -->
    <section v-if="order && !paid" class="card">
      <p class="pending">运营确认收款后才能导入名单</p>
    </section>

    <template v-else>
      <section class="card">
        <ol class="step-list">
          <li>
            <span class="n">1</span>
            <div class="body">
              <div class="step-ttl">下载模板</div>
              <div class="muted">三列：姓名、手机号、身份证号。一行一人，最多 5,000 行</div>
              <button type="button" class="btn-sm step-btn" @click="downloadTemplate">下载模板</button>
            </div>
          </li>
          <li>
            <span class="n">2</span>
            <div class="body">
              <div class="step-ttl">上传名单</div>
              <FilePicker accept=".xlsx,.xls" :max-size="5 * 1024 * 1024" text="选择 xlsx 文件" hint="xlsx 文件，不超过 5MB" :disabled="importing" @file="onFile" @error="onError" />
              <div v-if="error" class="form-error" role="alert">{{ error }}</div>
            </div>
          </li>
        </ol>
      </section>

      <section v-if="result" class="card">
        <h2 class="ttl">导入结果</h2>
        <div class="stats">
          <div><b>{{ result.total ?? '—' }}</b><small>总行数</small></div>
          <div><b class="text-ok">{{ result.success ?? '—' }}</b><small>成功开卡</small></div>
          <div><b class="text-danger">{{ result.failed ?? '—' }}</b><small>错误行</small></div>
          <div><b>{{ result.errors?.length ?? 0 }}</b><small>错误示例</small></div>
        </div>
        <table v-if="result.errors?.length" class="tbl">
          <thead>
            <tr><th>行</th><th>原因</th><th>值</th></tr>
          </thead>
          <tbody>
            <tr v-for="(e, i) in result.errors.slice(0, 20)" :key="i"><td>{{ e.row }}</td><td>{{ e.reason }}</td><td>{{ e.value }}</td></tr>
          </tbody>
        </table>
        <button v-if="result?.errorFileUrl" type="button" class="btn-ghost err-btn" @click="openErrorFile">只下载错误行</button>
      </section>
    </template>

    <div class="dock btnrow">
      <button type="button" class="btn-ghost" @click="switchToCodes">改用兑换码</button>
      <button type="button" class="btn-primary" @click="nextStep">下一步：进度与对账</button>
    </div>
  </div>
</template>

<style scoped>
.pending {
  margin: 0;
  font-size: var(--fs-body);
  color: var(--yq-text-2);
}
.step-ttl {
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.4;
}
.step-btn {
  margin-top: 8px;
}
.err-btn {
  margin-top: 12px;
}
</style>
