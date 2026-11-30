<script setup lang="ts">
// B2 卡产品与价格规则：#51~#55；修改学生卡限量须超管二次确认（superPassword）
import { computed, onMounted, reactive, ref } from 'vue'
import { createProduct, fetchPriceRules, fetchProducts, savePriceRule, updateProduct, type CardProduct, type PriceRule, type PriceRuleBody } from '../api/product'
import { usePaging } from '../composables/usePaging'
import StatusTag from '../components/base/StatusTag.vue'
import { CHANNEL_TYPE_OPTIONS, channelTypeText, formatCount } from '../utils/trade'
import { formatMoney } from '../utils/format'
import { apiErrorCode } from '../utils/errors'
import { confirmBox, showApiError, success } from '../utils/feedback'

const { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed } = usePaging()
const products = ref<CardProduct[]>([])
const currentProduct = ref<number | ''>('')
const rules = ref<PriceRule[]>([])
const rulesLoading = ref(false)

/** 学生卡渠道（channelType=3）的限量修改需要超管二次确认 */
const STUDENT_CHANNEL = 3

// ---- 产品 ----
const productVisible = ref(false)
const productSaving = ref(false)
const productForm = reactive({
  id: 0,
  productName: '',
  validDays: 365,
  realnameLimitDays: 90,
  benefitDesc: '',
  usageRules: '',
  refundRuleText: '',
  sort: 0,
  status: 1,
})
const productRules = {
  productName: [{ required: true, message: '请输入产品名称', trigger: 'blur' }],
}
const productFormRef = ref()

async function loadProducts(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchProducts({ pageNo: pageNo.value, pageSize: pageSize.value })
    if (retreatIfOverflowed(page?.list?.length ?? 0)) { await loadProducts(); return }
    products.value = page?.list ?? []
    total.value = page?.total ?? 0
    loaded.value = true
    // 默认选中第一个产品，加载其价格规则
    if (currentProduct.value === '' && products.value.length > 0) currentProduct.value = products.value[0].id
    if (currentProduct.value !== '') loadRules()
  } catch (e) {
    showApiError(e, '产品列表加载失败')
  } finally {
    loading.value = false
  }
}

function openCreateProduct(): void {
  Object.assign(productForm, { id: 0, productName: '', validDays: 365, realnameLimitDays: 90, benefitDesc: '', usageRules: '', refundRuleText: '', sort: 0, status: 1 })
  productVisible.value = true
}

function openEditProduct(p: CardProduct): void {
  Object.assign(productForm, {
    id: p.id,
    productName: p.productName,
    validDays: p.validDays ?? 365,
    realnameLimitDays: p.realnameLimitDays ?? 90,
    benefitDesc: p.benefitDesc ?? '',
    usageRules: p.usageRules ?? '',
    refundRuleText: p.refundRuleText ?? '',
    sort: p.sort ?? 0,
    status: p.status ?? 1,
  })
  productVisible.value = true
}

async function saveProduct(): Promise<void> {
  if (productSaving.value) return
  const valid = await productFormRef.value?.validate().then(() => true).catch(() => false)
  if (!valid) return
  productSaving.value = true
  try {
    const body = {
      productName: productForm.productName.trim(),
      validDays: productForm.validDays,
      realnameLimitDays: productForm.realnameLimitDays,
      benefitDesc: productForm.benefitDesc,
      usageRules: productForm.usageRules,
      refundRuleText: productForm.refundRuleText,
      sort: productForm.sort,
      status: productForm.status,
    }
    if (productForm.id) await updateProduct(productForm.id, body)
    else await createProduct(body)
    success(productForm.id ? '产品已更新' : '产品已创建')
    productVisible.value = false
    await loadProducts()
  } catch (e) {
    showApiError(e, '保存失败')
  } finally {
    productSaving.value = false
  }
}

async function toggleStatus(p: CardProduct): Promise<void> {
  const next = p.status === 1 ? 0 : 1
  const ok = await confirmBox(next === 1 ? `确认上架「${p.productName}」？` : `确认下架「${p.productName}」？下架后用户不能再购买。`, next === 1 ? '上架' : '下架', { type: 'warning' })
  if (!ok) return
  try {
    await updateProduct(p.id, {
      productName: p.productName,
      validDays: p.validDays ?? 365,
      realnameLimitDays: p.realnameLimitDays ?? 90,
      benefitDesc: p.benefitDesc ?? '',
      usageRules: p.usageRules ?? '',
      refundRuleText: p.refundRuleText ?? '',
      sort: p.sort ?? 0,
      status: next,
    })
    success(next === 1 ? '已上架' : '已下架')
    await loadProducts()
  } catch (e) {
    showApiError(e, '操作失败')
  }
}

// ---- 价格规则 ----
async function loadRules(): Promise<void> {
  if (currentProduct.value === '') {
    rules.value = []
    return
  }
  rulesLoading.value = true
  try {
    const list = await fetchPriceRules(currentProduct.value)
    rules.value = Array.isArray(list) ? list : []
  } catch (e) {
    showApiError(e, '价格规则加载失败')
    rules.value = []
  } finally {
    rulesLoading.value = false
  }
}

function onProductChange(): void {
  loadRules()
}

const ruleVisible = ref(false)
const ruleSaving = ref(false)
const ruleForm = reactive({
  id: 0,
  productId: 0,
  channelType: 2,
  price: '',
  minQty: 1,
  maxQty: 999999,
  stockLimit: 0,
  startTime: '',
  endTime: '',
  status: 1,
  /** 编辑学生卡规则且改了限量时必填 */
  superPassword: '',
  /** 编辑前的限量，用来判断是否改动 */
  originalStockLimit: 0,
  originalChannelType: 0,
})
const ruleFormRef = ref()
const ruleErrors = reactive({ price: '', qty: '', superPassword: '' })

const editingStudentRule = computed(() => ruleForm.id !== 0 && ruleForm.originalChannelType === STUDENT_CHANNEL)
const stockLimitChanged = computed(() => ruleForm.originalStockLimit !== ruleForm.stockLimit)
const needSuperPassword = computed(() => editingStudentRule.value && stockLimitChanged.value)

function openCreateRule(): void {
  if (currentProduct.value === '') {
    showApiError(new Error('请先选择产品'), '请先选择产品')
    return
  }
  Object.assign(ruleForm, {
    id: 0,
    productId: Number(currentProduct.value),
    channelType: 2,
    price: '',
    minQty: 1,
    maxQty: 999999,
    stockLimit: 0,
    startTime: '',
    endTime: '',
    status: 1,
    superPassword: '',
    originalStockLimit: 0,
    originalChannelType: 0,
  })
  clearRuleErrors()
  ruleVisible.value = true
}

function openEditRule(r: PriceRule): void {
  Object.assign(ruleForm, {
    id: r.id,
    productId: r.productId,
    channelType: r.channelType,
    price: r.price,
    minQty: r.minQty ?? 1,
    maxQty: r.maxQty ?? 999999,
    stockLimit: r.stockLimit ?? 0,
    startTime: r.startTime ?? '',
    endTime: r.endTime ?? '',
    status: r.status ?? 1,
    superPassword: '',
    originalStockLimit: r.stockLimit ?? 0,
    originalChannelType: r.channelType,
  })
  clearRuleErrors()
  ruleVisible.value = true
}

function clearRuleErrors(): void {
  ruleErrors.price = ''
  ruleErrors.qty = ''
  ruleErrors.superPassword = ''
}

/** 价格 0.01~9999.00；minQty < maxQty；stockLimit 0 为不限 */
function validateRule(): boolean {
  clearRuleErrors()
  const price = Number(ruleForm.price)
  if (!ruleForm.price || Number.isNaN(price) || price < 0.01 || price > 9999) ruleErrors.price = '单价须在 0.01~9999.00 之间'
  if (!(Number(ruleForm.minQty) < Number(ruleForm.maxQty))) ruleErrors.qty = '最小卡量须小于最大卡量'
  if (needSuperPassword.value && !ruleForm.superPassword) ruleErrors.superPassword = '请输入超管密码'
  return !ruleErrors.price && !ruleErrors.qty && !ruleErrors.superPassword
}

function limitText(v: number | undefined): string {
  return v ? formatCount(v) : '不限'
}

async function saveRule(): Promise<void> {
  if (ruleSaving.value) return
  if (!validateRule()) return
  if (needSuperPassword.value) {
    const ok = await confirmBox(`学生卡限量将从 ${limitText(ruleForm.originalStockLimit)} 改为 ${limitText(ruleForm.stockLimit)}，确认提交？`, '修改学生卡限量', { type: 'warning' })
    if (!ok) return
  }
  ruleSaving.value = true
  try {
    const body: PriceRuleBody = {
      id: ruleForm.id || undefined,
      productId: ruleForm.productId,
      channelType: ruleForm.channelType,
      price: Number(ruleForm.price).toFixed(2),
      minQty: ruleForm.minQty,
      maxQty: ruleForm.maxQty,
      stockLimit: ruleForm.stockLimit,
      startTime: ruleForm.startTime || undefined,
      endTime: ruleForm.endTime || undefined,
      status: ruleForm.status,
    }
    if (needSuperPassword.value) body.superPassword = ruleForm.superPassword
    await savePriceRule(body)
    success(ruleForm.id ? '价格规则已更新' : '价格规则已创建')
    ruleVisible.value = false
    await loadRules()
  } catch (e) {
    if (apiErrorCode(e) === 2002) showApiError(e, '只有超级管理员能修改学生卡限量')
    else showApiError(e, '保存失败')
  } finally {
    ruleSaving.value = false
  }
}

function qtyText(r: PriceRule): string {
  const min = r.minQty ?? 1
  const max = r.maxQty
  if (!max || max >= 999999) return `≥ ${formatCount(min)}`
  return `${formatCount(min)} ~ ${formatCount(max)}`
}

function periodText(r: PriceRule): string {
  if (!r.startTime && !r.endTime) return '长期'
  return `${r.startTime || '不限'} 至 ${r.endTime || '不限'}`
}

onMounted(loadProducts)

defineExpose({ loadProducts, loadRules, openCreateProduct, saveProduct, openCreateRule, openEditRule, saveRule, toggleStatus, needSuperPassword })
</script>

<template>
  <div class="page">
    <section class="panel" v-loading="loading">
      <div class="panel-head">
        <h2 class="panel-title">产品</h2>
        <el-button type="primary" @click="openCreateProduct">新增产品</el-button>
      </div>
      <el-table :data="products" empty-text="还没有产品">
        <el-table-column prop="productName" label="产品名称" min-width="200" />
        <el-table-column label="有效期" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ row.validDays ?? '—' }}</span> 天</template>
        </el-table-column>
        <el-table-column label="实名期限" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ row.realnameLimitDays ?? '—' }}</span> 天</template>
        </el-table-column>
        <el-table-column label="排序" width="80" align="right">
          <template #default="{ row }"><span class="num">{{ row.sort ?? 0 }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><StatusTag :text="row.statusName || (row.status === 1 ? '上架' : '下架')" :type="row.status === 1 ? 'success' : 'info'" /></template>
        </el-table-column>
        <el-table-column label="操作" width="130">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEditProduct(row)">编辑</el-button>
            <el-button link :type="row.status === 1 ? 'danger' : 'primary'" @click="toggleStatus(row)">{{ row.status === 1 ? '下架' : '上架' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNo"
        v-model:page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next, sizes"
        :page-sizes="[10, 20, 50, 100]"
        class="pager"
        @current-change="loadProducts"
        @size-change="toFirstPage"
      />
    </section>

    <section class="panel" v-loading="rulesLoading">
      <div class="panel-head">
        <div class="panel-head-left">
          <h2 class="panel-title">价格规则</h2>
          <el-select v-model="currentProduct" placeholder="选择产品" style="width: 220px" @change="onProductChange">
            <el-option v-for="p in products" :key="p.id" :label="p.productName" :value="p.id" />
          </el-select>
        </div>
        <el-button type="primary" :disabled="currentProduct === ''" @click="openCreateRule">新增规则</el-button>
      </div>
      <el-table :data="rules" empty-text="这个产品还没有价格规则">
        <el-table-column label="渠道" width="110">
          <template #default="{ row }">{{ channelTypeText(row.channelType) }}</template>
        </el-table-column>
        <el-table-column label="单价" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ formatMoney(row.price) }}</span></template>
        </el-table-column>
        <el-table-column label="卡量区间" width="150">
          <template #default="{ row }"><span class="num">{{ qtyText(row) }}</span> 张</template>
        </el-table-column>
        <el-table-column label="限量" width="110" align="right">
          <template #default="{ row }">{{ limitText(row.stockLimit) }}</template>
        </el-table-column>
        <el-table-column label="已售" width="100" align="right">
          <template #default="{ row }"><span class="num">{{ formatCount(row.soldCount ?? 0) }}</span></template>
        </el-table-column>
        <el-table-column label="生效时间" min-width="300">
          <template #default="{ row }"><span class="num">{{ periodText(row) }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><StatusTag :text="row.status === 1 ? '启用' : '停用'" :type="row.status === 1 ? 'success' : 'info'" /></template>
        </el-table-column>
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEditRule(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- 产品表单 -->
    <el-drawer v-model="productVisible" :title="productForm.id ? '编辑产品' : '新增产品'" size="480px" destroy-on-close>
      <el-form ref="productFormRef" :model="productForm" :rules="productRules" label-width="100px" @submit.prevent>
        <el-form-item label="产品名称" prop="productName"><el-input v-model="productForm.productName" maxlength="50" /></el-form-item>
        <el-form-item label="有效期"><el-input-number v-model="productForm.validDays" :min="1" :max="3650" /><span class="unit">天</span></el-form-item>
        <el-form-item label="实名期限"><el-input-number v-model="productForm.realnameLimitDays" :min="1" :max="3650" /><span class="unit">天</span></el-form-item>
        <el-form-item label="权益说明"><el-input v-model="productForm.benefitDesc" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="使用规则"><el-input v-model="productForm.usageRules" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="退改规则"><el-input v-model="productForm.refundRuleText" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="productForm.sort" :min="0" :max="9999" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="productForm.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="productVisible = false">取消</el-button>
        <el-button type="primary" :loading="productSaving" @click="saveProduct">保存</el-button>
      </template>
    </el-drawer>

    <!-- 价格规则表单 -->
    <el-drawer v-model="ruleVisible" :title="ruleForm.id ? '编辑价格规则' : '新增价格规则'" size="480px" destroy-on-close>
      <el-form ref="ruleFormRef" :model="ruleForm" label-width="100px" @submit.prevent>
        <el-form-item label="渠道">
          <el-radio-group v-model="ruleForm.channelType">
            <el-radio v-for="o in CHANNEL_TYPE_OPTIONS" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="单价" required :error="ruleErrors.price">
          <el-input v-model="ruleForm.price" placeholder="0.01~9999.00" style="width: 200px"><template #append>元</template></el-input>
        </el-form-item>
        <el-form-item label="卡量区间" required :error="ruleErrors.qty">
          <el-input-number v-model="ruleForm.minQty" :min="1" :max="200000" controls-position="right" style="width: 130px" />
          <span class="range-sep">至</span>
          <el-input-number v-model="ruleForm.maxQty" :min="1" :max="999999" controls-position="right" style="width: 130px" />
        </el-form-item>
        <el-form-item label="限量">
          <el-input-number v-model="ruleForm.stockLimit" :min="0" :max="10000000" controls-position="right" style="width: 160px" />
          <span class="unit">张，0 表示不限</span>
        </el-form-item>
        <el-form-item label="生效时间">
          <el-date-picker v-model="ruleForm.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="开始时间" style="width: 100%" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker v-model="ruleForm.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="不填表示长期" style="width: 100%" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="ruleForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item v-if="needSuperPassword" label="超管密码" required :error="ruleErrors.superPassword">
          <el-input v-model="ruleForm.superPassword" type="password" show-password style="width: 260px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleVisible = false">取消</el-button>
        <el-button type="primary" :loading="ruleSaving" @click="saveRule">保存</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.panel-head-left {
  display: flex;
  align-items: center;
  gap: 12px;
}
.unit {
  margin-left: 8px;
  color: var(--yq-text-3);
  font-size: var(--fs-small);
}
.range-sep {
  margin: 0 8px;
  color: var(--yq-text-3);
}
</style>
