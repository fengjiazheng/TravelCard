<script setup lang="ts">
// B4 卡管理：#64 列表 + kpi；#65 冻结 / 解冻 / 延期 / 补发 / 换绑。四张指标卡改成可点的筛选标签。
import { computed, onMounted, reactive, ref } from 'vue'
import { cardAction, fetchCards, type CardAction, type CardKpi, type CardRow, type NewHolder } from '../api/card'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { CHANNEL_TYPE_OPTIONS, FREEZE_REASON_OPTIONS, REISSUE_REASON_OPTIONS, cardStatusTagType, cardStatusText, channelTypeText, formatCount, isValidIdCard, isValidMobile, isValidPersonName } from '../utils/trade'
import { rangeToDateTime } from '../utils/date'
import { apiErrorCode, apiErrorMessage } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'
import { hasRole } from '../utils/roles'

const canOps = computed(() => hasRole('OPERATOR'))

const filters = reactive({
  cardNo: '',
  mobileTail: '',
  idCardTail: '',
  channelType: '' as number | '',
  status: '' as number | '',
  range: null as [string, string] | null,
})
const more = ref(false)
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const rows = ref<CardRow[]>([])
const kpi = ref<CardKpi>({})
/** 「全部」的数量：不带状态筛选时的列表总数 */
const allCount = ref<number | undefined>()

// 卡状态筛选标签：点一下即筛选
const TAB_DEFS: Array<{ key: string; label: string; status: number | ''; countOf: () => number | undefined }> = [
  { key: 'all', label: '全部', status: '', countOf: () => allCount.value },
  { key: 'active', label: '有效', status: 1, countOf: () => kpi.value.active },
  { key: 'pending', label: '待实名', status: 0, countOf: () => kpi.value.pendingRealname },
  { key: 'frozen', label: '已冻结', status: 3, countOf: () => kpi.value.frozen },
  { key: 'refunded', label: '已退款', status: 4, countOf: () => kpi.value.refunded },
]
const activeTab = computed(() => TAB_DEFS.find((t) => t.status === filters.status)?.key ?? 'all')
const tabs = computed(() => TAB_DEFS.map((t) => ({ ...t, count: t.countOf() })))

function pickTab(t: (typeof TAB_DEFS)[number]): void {
  filters.status = t.status
  search()
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const r = rangeToDateTime(filters.range)
    const page = await fetchCards({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      cardNo: filters.cardNo.trim() || undefined,
      mobileTail: filters.mobileTail.trim() || undefined,
      idCardTail: filters.idCardTail.trim() || undefined,
      channelType: filters.channelType,
      status: filters.status,
      startDateFrom: r.startTime,
      startDateTo: r.endTime,
    })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await load(); return }
    rows.value = page?.list ?? []
    total.value = page?.total ?? 0
    kpi.value = page?.kpi ?? {}
    if (filters.status === '') allCount.value = page?.total
    loaded.value = true
  } catch (e) {
    showApiError(e, '卡列表加载失败')
  } finally {
    loading.value = false
  }
}

function search(): void {
  toFirstPage()
  load()
}

function resetFilters(): void {
  Object.assign(filters, { cardNo: '', mobileTail: '', idCardTail: '', channelType: '', status: '', range: null })
  search()
}

// ---- 卡操作对话框 ----
const ACTION_TITLES: Record<CardAction, string> = { freeze: '冻结', unfreeze: '解冻', extend: '延期', reissue: '补发', rebind: '换绑' }
/** 二次确认里要说明的后果（只有改变持卡人使用的操作需要） */
const ACTION_EFFECT: Partial<Record<CardAction, string>> = {
  freeze: '冻结后这张卡不能核销。',
  rebind: '换绑后原持卡人不再持有这张卡。',
}
const visible = ref(false)
const saving = ref(false)
const form = reactive({
  cardId: 0,
  cardNoTail: '',
  action: 'freeze' as CardAction,
  days: 30,
  reason: '' as string,
  reasonOther: '',
  newHolder: { realName: '', idCardNo: '', mobile: '' } as NewHolder,
  version: 0,
})
const errors = reactive({ days: '', reason: '', realName: '', idCardNo: '', mobile: '' })

const title = computed(() => ACTION_TITLES[form.action])
const reasonOptions = computed(() => (form.action === 'reissue' ? REISSUE_REASON_OPTIONS : FREEZE_REASON_OPTIONS))
const showReason = computed(() => form.action !== 'rebind')
const showDays = computed(() => form.action === 'extend')
const showHolder = computed(() => form.action === 'rebind')

function open(row: CardRow, action: CardAction): void {
  if (!canOps.value) return
  Object.assign(form, {
    cardId: row.cardId,
    cardNoTail: row.cardNoTail,
    action,
    days: 30,
    reason: '',
    reasonOther: '',
    newHolder: { realName: '', idCardNo: '', mobile: '' },
    version: row.version ?? 0,
  })
  clearErrors()
  visible.value = true
}

function clearErrors(): void {
  errors.days = ''
  errors.reason = ''
  errors.realName = ''
  errors.idCardNo = ''
  errors.mobile = ''
}

/** 身份证 18 位（末位可为 X）+ ISO 7064 MOD 11-2 校验位；手机号 11 位 */
function validate(): boolean {
  clearErrors()
  if (showDays.value && !(form.days >= 1 && form.days <= 365)) errors.days = '延期天数须为 1~365'
  if (showReason.value && !finalReason()) errors.reason = form.reason === '其他' ? '请填写具体原因' : '请选择原因'
  if (showHolder.value) {
    const h = form.newHolder
    const name = h.realName.trim()
    if (!(name.length >= 2 && name.length <= 20) || !isValidPersonName(name)) errors.realName = '姓名须为 2~20 个汉字或字母'
    if (!isValidIdCard(h.idCardNo.trim())) errors.idCardNo = '身份证号格式或校验位有误'
    if (!isValidMobile(h.mobile.trim())) errors.mobile = '手机号格式有误'
  }
  return !errors.days && !errors.reason && !errors.realName && !errors.idCardNo && !errors.mobile
}

function finalReason(): string {
  if (form.reason === '其他') return form.reasonOther.trim()
  return form.reason
}

async function submit(): Promise<void> {
  if (saving.value) return
  if (!validate()) return
  const effect = ACTION_EFFECT[form.action]
  const ok = await confirmBox(`确认对卡 …${form.cardNoTail} ${title.value}？${effect ?? ''}`, title.value, { type: 'warning' })
  if (!ok) return
  saving.value = true
  try {
    await cardAction(form.cardId, {
      action: form.action,
      days: showDays.value ? form.days : undefined,
      reason: finalReason(),
      newHolder: showHolder.value
        ? { realName: form.newHolder.realName.trim(), idCardNo: form.newHolder.idCardNo.trim().toUpperCase(), mobile: form.newHolder.mobile.trim() }
        : undefined,
      version: form.version,
    })
    success(`${title.value}成功`)
    visible.value = false
    await load()
  } catch (e) {
    const code = apiErrorCode(e)
    const msg = apiErrorMessage(e)
    if (code === 4001) showApiError(e, '同一证件最多 2 张卡')
    else if (code === 1001 && /版本|冲突|他人修改/.test(msg)) {
      showApiError(e, '这张卡刚被别人改过，请刷新后重试')
      await load()
    } else showApiError(e, '操作失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)

defineExpose({ load, open, submit, form, filters, pickTab })
</script>

<template>
  <div class="page">
    <div class="filter-tabs" role="tablist" aria-label="按卡状态筛选">
      <button v-for="t in tabs" :key="t.key" type="button" role="tab" class="filter-tab" :class="{ 'is-active': activeTab === t.key }" :aria-selected="activeTab === t.key" @click="pickTab(t)">
        {{ t.label }}
        <span class="num">{{ formatCount(t.count) }}</span>
      </button>
    </div>

    <div class="toolbar">
      <el-form inline :model="filters" class="toolbar-filters" @submit.prevent="search">
        <el-form-item label="卡号"><el-input v-model="filters.cardNo" placeholder="完整卡号或后 4 位" clearable style="width: 170px" @keyup.enter="search" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="filters.mobileTail" placeholder="后 4 位" maxlength="4" style="width: 110px" @keyup.enter="search" /></el-form-item>
        <el-form-item label="证件号"><el-input v-model="filters.idCardTail" placeholder="后 4 位" maxlength="4" style="width: 110px" @keyup.enter="search" /></el-form-item>
        <el-form-item label="渠道">
          <el-select v-model="filters.channelType" clearable placeholder="全部" style="width: 110px">
            <el-option v-for="o in CHANNEL_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="more" label="激活日期">
          <el-date-picker v-model="filters.range" type="daterange" value-format="YYYY-MM-DD HH:mm:ss" range-separator="至" start-placeholder="开始日期" end-placeholder="结束日期" style="width: 250px" />
        </el-form-item>
        <el-form-item>
          <el-button link type="primary" @click="more = !more">{{ more ? '收起' : '更多筛选' }}</el-button>
        </el-form-item>
      </el-form>
      <div class="toolbar-actions">
        <el-button @click="resetFilters">重置</el-button>
        <el-button type="primary" @click="search">查询</el-button>
      </div>
    </div>

    <section class="panel">
      <el-table :data="rows" v-loading="loading" empty-text="没有符合条件的卡">
        <el-table-column label="卡号" width="110">
          <template #default="{ row }"><span class="num">…{{ row.cardNoTail }}</span></template>
        </el-table-column>
        <el-table-column label="渠道" width="90">
          <template #default="{ row }">{{ channelTypeText(row.channelType) }}</template>
        </el-table-column>
        <el-table-column label="持卡人" min-width="140">
          <template #default="{ row }">{{ row.holderMask || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }"><StatusTag :text="cardStatusText(row.status, row.verifyStatus, row.statusName)" :type="cardStatusTagType(row.status, row.verifyStatus)" /></template>
        </el-table-column>
        <el-table-column label="激活日" width="120">
          <template #default="{ row }"><span class="num">{{ row.startDate || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="到期日" width="120">
          <template #default="{ row }"><span class="num">{{ row.expireDate || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="核销次数" width="100" align="right">
          <template #default="{ row }"><span class="num">{{ formatCount(row.verifyCount) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <template v-if="canOps">
              <el-button v-if="row.status === 1" link type="danger" @click="open(row, 'freeze')">冻结</el-button>
              <el-button v-if="row.status === 3" link type="primary" @click="open(row, 'unfreeze')">解冻</el-button>
              <el-button v-if="row.status === 1 || row.status === 2" link type="primary" @click="open(row, 'extend')">延期</el-button>
              <el-button v-if="row.status === 1" link type="primary" @click="open(row, 'reissue')">补发</el-button>
              <el-button v-if="row.status === 1" link type="primary" @click="open(row, 'rebind')">换绑</el-button>
            </template>
            <span v-else />
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="load" />
    </section>

    <!-- 卡操作对话框 -->
    <el-dialog v-model="visible" :title="title" width="520px" destroy-on-close>
      <el-form label-width="110px" @submit.prevent>
        <el-form-item label="卡号"><span class="num">…{{ form.cardNoTail }}</span></el-form-item>
        <el-form-item v-if="showDays" label="延期天数" required :error="errors.days">
          <el-input-number v-model="form.days" :min="1" :max="365" controls-position="right" style="width: 160px" />
        </el-form-item>
        <el-form-item v-if="showReason" label="原因" required :error="form.reason === '其他' ? '' : errors.reason">
          <el-select v-model="form.reason" placeholder="请选择" style="width: 220px">
            <el-option v-for="r in reasonOptions" :key="r" :label="r" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="showReason && form.reason === '其他'" label="具体原因" required :error="errors.reason">
          <el-input v-model="form.reasonOther" maxlength="100" placeholder="请填写" />
        </el-form-item>
        <template v-if="showHolder">
          <el-form-item label="新持卡人姓名" required :error="errors.realName"><el-input v-model="form.newHolder.realName" maxlength="20" /></el-form-item>
          <el-form-item label="身份证号" required :error="errors.idCardNo"><el-input v-model="form.newHolder.idCardNo" maxlength="18" /></el-form-item>
          <el-form-item label="手机号" required :error="errors.mobile"><el-input v-model="form.newHolder.mobile" maxlength="11" /></el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button :type="form.action === 'freeze' ? 'danger' : 'primary'" :loading="saving" @click="submit">{{ title }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>
