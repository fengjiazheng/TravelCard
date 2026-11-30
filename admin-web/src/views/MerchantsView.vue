<script setup lang="ts">
// B6 商户与权益：页签 ① 商户（#68~#70）② 权益（#71~#72，改 settlePrice 须填变更单号与生效日期）
import { computed, onMounted, reactive, ref } from 'vue'
import { fetchBenefits, saveBenefit, type Benefit } from '../api/benefit'
import { createMerchant, fetchMerchants, updateMerchant, type Merchant } from '../api/merchant'
import { fetchProducts } from '../api/product'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import UploadField from '../components/base/UploadField.vue'
import { MERCHANT_TIER_OPTIONS, BENEFIT_TYPE_OPTIONS, benefitTypeText, merchantTypeText, parseExcludeDates, onOffText } from '../utils/ops'
import { formatMoney } from '../utils/format'
import { apiErrorCode } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'

const activeTab = ref<'merchants' | 'benefits'>('merchants')

// ================= 商户 =================
const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const merchants = ref<Merchant[]>([])
const statusFilter = ref<number | ''>('')

async function loadMerchants(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchMerchants({ pageNo: pageNo.value, pageSize: pageSize.value, status: statusFilter.value })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await loadMerchants(); return }
    merchants.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
  } catch (e) {
    showApiError(e, '商户列表加载失败')
  } finally {
    loading.value = false
  }
}

function searchMerchants(): void {
  toFirstPage()
  loadMerchants()
}

const merchantVisible = ref(false)
const merchantSaving = ref(false)
const merchantForm = reactive({
  id: 0,
  merchantName: '',
  merchantType: 1,
  tier: 'A',
  regionName: '',
  address: '',
  lng: '' as string | number | null,
  lat: '' as string | number | null,
  openTime: '',
  phone: '',
  coverImgs: '' as string,
  intro: '',
  sort: 0,
  status: 1,
})
const merchantErrors = reactive({ merchantName: '' })

function openCreateMerchant(): void {
  Object.assign(merchantForm, { id: 0, merchantName: '', merchantType: 1, tier: 'A', regionName: '', address: '', lng: '', lat: '', openTime: '', phone: '', coverImgs: '', intro: '', sort: 0, status: 1 })
  merchantErrors.merchantName = ''
  merchantVisible.value = true
}

function openEditMerchant(m: Merchant): void {
  Object.assign(merchantForm, {
    id: m.id,
    merchantName: m.merchantName,
    merchantType: m.merchantType ?? 1,
    tier: m.tier ?? 'A',
    regionName: m.regionName ?? '',
    address: m.address ?? '',
    lng: m.lng ?? '',
    lat: m.lat ?? '',
    openTime: m.openTime ?? '',
    phone: m.phone ?? '',
    coverImgs: Array.isArray(m.coverImgs) ? m.coverImgs.join(',') : m.coverImgs ?? '',
    intro: m.intro ?? '',
    sort: m.sort ?? 0,
    status: m.status ?? 1,
  })
  merchantErrors.merchantName = ''
  merchantVisible.value = true
}

async function saveMerchant(): Promise<void> {
  if (merchantSaving.value) return
  merchantErrors.merchantName = ''
  if (!merchantForm.merchantName.trim()) {
    merchantErrors.merchantName = '请输入名称'
    return
  }
  merchantSaving.value = true
  try {
    const body = {
      merchantName: merchantForm.merchantName.trim(),
      merchantType: merchantForm.merchantType,
      tier: merchantForm.tier,
      regionName: merchantForm.regionName,
      address: merchantForm.address,
      lng: merchantForm.lng === '' ? null : Number(merchantForm.lng),
      lat: merchantForm.lat === '' ? null : Number(merchantForm.lat),
      openTime: merchantForm.openTime,
      phone: merchantForm.phone,
      coverImgs: merchantForm.coverImgs
        ? merchantForm.coverImgs
            .split(/[,，\n]/)
            .map((s) => s.trim())
            .filter(Boolean)
        : [],
      intro: merchantForm.intro,
      sort: merchantForm.sort,
      status: merchantForm.status,
    }
    if (merchantForm.id) {
      const ok = await confirmBox(`确认保存对「${merchantForm.merchantName.trim()}」的修改？`, '编辑商户', { type: 'warning' })
      if (!ok) return
      await updateMerchant(merchantForm.id, body)
    } else {
      await createMerchant(body)
    }
    success(merchantForm.id ? '商户已更新' : '商户已创建')
    merchantVisible.value = false
    await Promise.all([loadMerchants(), loadMerchantOptions()])
  } catch (e) {
    showApiError(e, '保存失败')
  } finally {
    merchantSaving.value = false
  }
}

/** 权益页签的商户下拉（最多 100 条） */
const merchantOptions = ref<Merchant[]>([])
async function loadMerchantOptions(): Promise<void> {
  try {
    const page = await fetchMerchants({ pageNo: 1, pageSize: 100 })
    merchantOptions.value = page?.list ?? []
  } catch {
    merchantOptions.value = []
  }
}

// ================= 权益 =================
const benefitFilter = reactive({ merchantId: '' as number | '', productId: '' as number | '' })
const benefits = ref<Benefit[]>([])
const benefitsLoading = ref(false)
const productOptions = ref<Array<{ id: number; productName: string }>>([])

async function loadProducts(): Promise<void> {
  try {
    const page = await fetchProducts({ pageNo: 1, pageSize: 100 })
    productOptions.value = page?.list ?? []
  } catch {
    productOptions.value = []
  }
}

async function loadBenefits(): Promise<void> {
  benefitsLoading.value = true
  try {
    const list = await fetchBenefits({ merchantId: benefitFilter.merchantId, productId: benefitFilter.productId })
    benefits.value = Array.isArray(list) ? list : []
  } catch (e) {
    showApiError(e, '权益列表加载失败')
    benefits.value = []
  } finally {
    benefitsLoading.value = false
  }
}

const benefitVisible = ref(false)
const benefitSaving = ref(false)
const benefitForm = reactive({
  id: 0,
  merchantId: '' as number | '',
  productId: '' as number | '',
  benefitType: 1,
  discountRate: 100,
  limitPerDay: 1,
  limitPerYear: 0,
  excludeDates: '',
  settlePrice: '',
  validFrom: '',
  validTo: '',
  benefitDesc: '',
  status: 1,
  changeOrderNo: '',
  changeEffectiveDate: '',
  originalSettlePrice: '',
})
const benefitErrors = reactive({ merchantId: '', productId: '', settlePrice: '', change: '', valid: '' })

const editing = computed(() => benefitForm.id !== 0)
/** 编辑时改了结算单价 → 必须填变更单号 + 生效日期（前端校验；1001 展示后端 msg） */
const priceChanged = computed(() => editing.value && Number(benefitForm.settlePrice) !== Number(benefitForm.originalSettlePrice))

function openCreateBenefit(): void {
  Object.assign(benefitForm, {
    id: 0,
    merchantId: benefitFilter.merchantId || '',
    productId: benefitFilter.productId || productOptions.value[0]?.id || '',
    benefitType: 1,
    discountRate: 100,
    limitPerDay: 1,
    limitPerYear: 0,
    excludeDates: '',
    settlePrice: '',
    validFrom: '',
    validTo: '',
    benefitDesc: '',
    status: 1,
    changeOrderNo: '',
    changeEffectiveDate: '',
    originalSettlePrice: '',
  })
  clearBenefitErrors()
  benefitVisible.value = true
}

function openEditBenefit(b: Benefit): void {
  Object.assign(benefitForm, {
    id: b.id,
    merchantId: b.merchantId,
    productId: b.productId,
    benefitType: b.benefitType,
    discountRate: Number(b.discountRate ?? 100),
    limitPerDay: b.limitPerDay ?? 1,
    limitPerYear: b.limitPerYear ?? 0,
    excludeDates: parseExcludeDates(b.excludeDates).join('\n'),
    settlePrice: b.settlePrice,
    validFrom: b.validFrom ?? '',
    validTo: b.validTo ?? '',
    benefitDesc: b.benefitDesc ?? '',
    status: b.status ?? 1,
    changeOrderNo: b.changeOrderNo ?? '',
    changeEffectiveDate: b.changeEffectiveDate ?? '',
    originalSettlePrice: b.settlePrice,
  })
  clearBenefitErrors()
  benefitVisible.value = true
}

function clearBenefitErrors(): void {
  benefitErrors.merchantId = ''
  benefitErrors.productId = ''
  benefitErrors.settlePrice = ''
  benefitErrors.change = ''
  benefitErrors.valid = ''
}

function validateBenefit(): boolean {
  clearBenefitErrors()
  if (benefitForm.merchantId === '') benefitErrors.merchantId = '请选择商户'
  if (benefitForm.productId === '') benefitErrors.productId = '请选择卡产品'
  const price = Number(benefitForm.settlePrice)
  if (!benefitForm.settlePrice || Number.isNaN(price) || price <= 0) benefitErrors.settlePrice = '结算单价须大于 0'
  if (priceChanged.value && (!benefitForm.changeOrderNo.trim() || !benefitForm.changeEffectiveDate)) benefitErrors.change = '改了结算单价，请填写变更单号和生效日期'
  if (benefitForm.validFrom && benefitForm.validTo && benefitForm.validFrom > benefitForm.validTo) benefitErrors.valid = '开始日不能晚于结束日'
  return !benefitErrors.merchantId && !benefitErrors.productId && !benefitErrors.settlePrice && !benefitErrors.change && !benefitErrors.valid
}

async function saveBenefitRule(): Promise<void> {
  if (benefitSaving.value) return
  if (!validateBenefit()) return
  benefitSaving.value = true
  try {
    await saveBenefit({
      id: benefitForm.id || undefined,
      merchantId: Number(benefitForm.merchantId),
      productId: Number(benefitForm.productId),
      benefitType: benefitForm.benefitType,
      discountRate: benefitForm.benefitType === 2 ? benefitForm.discountRate : undefined,
      limitPerDay: benefitForm.limitPerDay,
      limitPerYear: benefitForm.limitPerYear,
      excludeDates: benefitForm.excludeDates
        .split(/[\n,，]/)
        .map((s) => s.trim())
        .filter(Boolean),
      settlePrice: Number(benefitForm.settlePrice).toFixed(2),
      validFrom: benefitForm.validFrom || undefined,
      validTo: benefitForm.validTo || undefined,
      benefitDesc: benefitForm.benefitDesc,
      status: benefitForm.status,
      changeOrderNo: priceChanged.value ? benefitForm.changeOrderNo.trim() : undefined,
      changeEffectiveDate: priceChanged.value ? benefitForm.changeEffectiveDate : undefined,
    })
    success(benefitForm.id ? '权益已更新' : '权益已创建')
    benefitVisible.value = false
    await loadBenefits()
  } catch (e) {
    if (apiErrorCode(e) === 1001) showApiError(e, '这个商户已经有该卡产品的权益，或缺少变更单号')
    else showApiError(e, '保存失败')
  } finally {
    benefitSaving.value = false
  }
}

function excludeText(b: Benefit): string {
  const arr = parseExcludeDates(b.excludeDates)
  return arr.length ? arr.join('、') : '—'
}

function validText(b: Benefit): string {
  if (!b.validFrom && !b.validTo) return '长期'
  return `${b.validFrom || '不限'} 至 ${b.validTo || '不限'}`
}

function productNameOf(b: Benefit): string {
  return b.productName || productOptions.value.find((p) => p.id === b.productId)?.productName || String(b.productId ?? '—')
}
function merchantNameOf(b: Benefit): string {
  return b.merchantName || merchantOptions.value.find((m) => m.id === b.merchantId)?.merchantName || String(b.merchantId ?? '—')
}

onMounted(() => {
  loadMerchants()
  loadMerchantOptions()
  loadProducts()
  loadBenefits()
})

defineExpose({ loadMerchants, loadBenefits, openCreateMerchant, openEditMerchant, saveMerchant, openCreateBenefit, openEditBenefit, saveBenefitRule, priceChanged })
</script>

<template>
  <div class="page">
    <el-tabs v-model="activeTab">
      <!-- ============ 商户 ============ -->
      <el-tab-pane label="商户" name="merchants">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="{ status: statusFilter }" class="toolbar-filters" @submit.prevent="searchMerchants">
              <el-form-item label="状态">
                <el-select v-model="statusFilter" clearable placeholder="全部" style="width: 120px" @change="searchMerchants">
                  <el-option label="启用" :value="1" />
                  <el-option label="停用" :value="0" />
                </el-select>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button type="primary" @click="openCreateMerchant">新增商户</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="merchants" v-loading="loading" empty-text="没有符合条件的商户">
              <el-table-column prop="merchantName" label="名称" min-width="160" />
              <el-table-column label="类型" width="80">
                <template #default="{ row }">{{ merchantTypeText(row.merchantType ?? 1) }}</template>
              </el-table-column>
              <el-table-column label="档位" width="70">
                <template #default="{ row }"><span class="num">{{ row.tier || '—' }}</span></template>
              </el-table-column>
              <el-table-column prop="regionName" label="区域" width="110">
                <template #default="{ row }">{{ row.regionName || '—' }}</template>
              </el-table-column>
              <el-table-column label="开放时间" width="120">
                <template #default="{ row }"><span class="num">{{ row.openTime || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="电话" width="130">
                <template #default="{ row }"><span class="num">{{ row.phone || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="状态" width="90">
                <template #default="{ row }"><StatusTag :text="onOffText(row.status ?? 1)" :type="row.status === 1 ? 'success' : 'info'" /></template>
              </el-table-column>
              <el-table-column label="操作" width="80">
                <template #default="{ row }"><el-button link type="primary" @click="openEditMerchant(row)">编辑</el-button></template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50, 100]" class="pager" @current-change="loadMerchants" />
          </section>
        </div>
      </el-tab-pane>

      <!-- ============ 权益 ============ -->
      <el-tab-pane label="权益" name="benefits">
        <div class="page">
          <div class="toolbar">
            <el-form inline :model="benefitFilter" class="toolbar-filters" @submit.prevent="loadBenefits">
              <el-form-item label="商户">
                <el-select v-model="benefitFilter.merchantId" clearable filterable placeholder="全部" style="width: 200px" @change="loadBenefits">
                  <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="卡产品">
                <el-select v-model="benefitFilter.productId" clearable placeholder="全部" style="width: 200px" @change="loadBenefits">
                  <el-option v-for="p in productOptions" :key="p.id" :label="p.productName" :value="p.id" />
                </el-select>
              </el-form-item>
            </el-form>
            <div class="toolbar-actions">
              <el-button type="primary" @click="openCreateBenefit">新增权益</el-button>
            </div>
          </div>
          <section class="panel">
            <el-table :data="benefits" v-loading="benefitsLoading" empty-text="没有符合条件的权益">
              <el-table-column label="卡产品" min-width="140">
                <template #default="{ row }">{{ productNameOf(row) }}</template>
              </el-table-column>
              <el-table-column label="商户" min-width="130">
                <template #default="{ row }">{{ merchantNameOf(row) }}</template>
              </el-table-column>
              <el-table-column label="权益类型" width="110">
                <template #default="{ row }">{{ benefitTypeText(row.benefitType) }}</template>
              </el-table-column>
              <el-table-column label="折扣" width="70" align="right">
                <template #default="{ row }"><span class="num">{{ row.benefitType === 2 ? `${row.discountRate ?? '—'}%` : '—' }}</span></template>
              </el-table-column>
              <el-table-column label="每日限次" width="90" align="right">
                <template #default="{ row }"><span class="num">{{ row.limitPerDay ?? '—' }}</span></template>
              </el-table-column>
              <el-table-column label="年度限次" width="90" align="right">
                <template #default="{ row }"><span class="num">{{ row.limitPerYear || '不限' }}</span></template>
              </el-table-column>
              <el-table-column label="不可用日期" min-width="170">
                <template #default="{ row }"><span class="num">{{ excludeText(row) }}</span></template>
              </el-table-column>
              <el-table-column label="结算单价" width="110" align="right">
                <template #default="{ row }"><span class="num">{{ formatMoney(row.settlePrice) }}</span></template>
              </el-table-column>
              <el-table-column label="有效期" min-width="190">
                <template #default="{ row }"><span class="num">{{ validText(row) }}</span></template>
              </el-table-column>
              <el-table-column label="状态" width="80">
                <template #default="{ row }"><StatusTag :text="onOffText(row.status ?? 1)" :type="row.status === 1 ? 'success' : 'info'" /></template>
              </el-table-column>
              <el-table-column label="操作" width="80" fixed="right">
                <template #default="{ row }"><el-button link type="primary" @click="openEditBenefit(row)">编辑</el-button></template>
              </el-table-column>
            </el-table>
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 商户表单 -->
    <el-drawer v-model="merchantVisible" :title="merchantForm.id ? '编辑商户' : '新增商户'" size="520px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="名称" required :error="merchantErrors.merchantName"><el-input v-model="merchantForm.merchantName" maxlength="50" /></el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="merchantForm.merchantType">
            <el-radio :value="1">景区</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="档位">
          <el-radio-group v-model="merchantForm.tier">
            <el-radio v-for="t in MERCHANT_TIER_OPTIONS" :key="t.value" :value="t.value">{{ t.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="区域"><el-input v-model="merchantForm.regionName" maxlength="50" style="width: 220px" /></el-form-item>
        <el-form-item label="地址"><el-input v-model="merchantForm.address" maxlength="120" /></el-form-item>
        <el-form-item label="坐标">
          <el-input v-model="merchantForm.lng" placeholder="经度" style="width: 150px" />
          <span class="coord-sep">,</span>
          <el-input v-model="merchantForm.lat" placeholder="纬度" style="width: 150px" />
        </el-form-item>
        <el-form-item label="开放时间"><el-input v-model="merchantForm.openTime" placeholder="如 08:30-17:30" style="width: 220px" /></el-form-item>
        <el-form-item label="电话"><el-input v-model="merchantForm.phone" maxlength="20" style="width: 220px" /></el-form-item>
        <el-form-item label="图片">
          <div class="full">
            <UploadField :model-value="merchantForm.coverImgs.split(/[,，]/)[0] ?? ''" biz-type="merchant" accept="image/*" text="上传图片" @update:model-value="merchantForm.coverImgs = merchantForm.coverImgs ? merchantForm.coverImgs + ',' + $event : $event" />
            <el-input v-model="merchantForm.coverImgs" type="textarea" :rows="2" placeholder="多个地址用逗号隔开" class="imgs-input" />
          </div>
        </el-form-item>
        <el-form-item label="简介"><el-input v-model="merchantForm.intro" type="textarea" :rows="2" maxlength="300" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="merchantForm.sort" :min="0" :max="9999" /></el-form-item>
        <el-form-item label="状态"><el-switch v-model="merchantForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="merchantVisible = false">取消</el-button>
        <el-button type="primary" :loading="merchantSaving" @click="saveMerchant">保存</el-button>
      </template>
    </el-drawer>

    <!-- 权益表单 -->
    <el-drawer v-model="benefitVisible" :title="benefitForm.id ? '编辑权益' : '新增权益'" size="520px" destroy-on-close>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="卡产品" required :error="benefitErrors.productId">
          <el-select v-model="benefitForm.productId" style="width: 100%">
            <el-option v-for="p in productOptions" :key="p.id" :label="p.productName" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="商户" required :error="benefitErrors.merchantId">
          <el-select v-model="benefitForm.merchantId" filterable style="width: 100%">
            <el-option v-for="m in merchantOptions" :key="m.id" :label="m.merchantName" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="权益类型">
          <el-radio-group v-model="benefitForm.benefitType">
            <el-radio v-for="o in BENEFIT_TYPE_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="benefitForm.benefitType === 2" label="折扣">
          <el-input-number v-model="benefitForm.discountRate" :min="1" :max="100" /><span class="unit">%</span>
        </el-form-item>
        <el-form-item label="每日限次">
          <el-input-number v-model="benefitForm.limitPerDay" :min="0" :max="99" /><span class="unit">次，0 表示不限</span>
        </el-form-item>
        <el-form-item label="年度限次">
          <el-input-number v-model="benefitForm.limitPerYear" :min="0" :max="999" /><span class="unit">次，0 表示不限</span>
        </el-form-item>
        <el-form-item label="不可用日期">
          <el-input v-model="benefitForm.excludeDates" type="textarea" :rows="2" placeholder="每行一个日期或区间，如 2026-10-01~2026-10-07" />
        </el-form-item>
        <el-form-item label="结算单价" required :error="benefitErrors.settlePrice">
          <el-input v-model="benefitForm.settlePrice" style="width: 200px"><template #append>元 / 次</template></el-input>
        </el-form-item>
        <template v-if="priceChanged">
          <el-form-item label="变更单号" required :error="benefitErrors.change"><el-input v-model="benefitForm.changeOrderNo" maxlength="50" /></el-form-item>
          <el-form-item label="生效日期" required>
            <el-date-picker v-model="benefitForm.changeEffectiveDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" style="width: 200px" />
          </el-form-item>
        </template>
        <el-form-item label="有效期" :error="benefitErrors.valid">
          <el-date-picker v-model="benefitForm.validFrom" type="date" value-format="YYYY-MM-DD" placeholder="开始日" style="width: 150px" />
          <span class="range-sep">至</span>
          <el-date-picker v-model="benefitForm.validTo" type="date" value-format="YYYY-MM-DD" placeholder="结束日" style="width: 150px" />
        </el-form-item>
        <el-form-item label="权益说明"><el-input v-model="benefitForm.benefitDesc" maxlength="200" placeholder="如：免首道门票" /></el-form-item>
        <el-form-item label="状态"><el-switch v-model="benefitForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="benefitVisible = false">取消</el-button>
        <el-button type="primary" :loading="benefitSaving" @click="saveBenefitRule">保存</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.full {
  width: 100%;
}
.imgs-input {
  margin-top: 6px;
}
.coord-sep,
.range-sep {
  margin: 0 8px;
  color: var(--yq-text-3);
}
.unit {
  margin-left: 8px;
  color: var(--yq-text-3);
  font-size: var(--fs-small);
}
</style>
