<script setup lang="ts">
// G1 团购下单（文档 4.3 G1）：#2 取第一个上架产品与工会价；卡量 1~200,000；阶梯价自动匹配并高亮；#41 先存草稿 → G2
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import { createOrder, fetchProducts, type CardProduct, type ProductPrice } from '../api/order'
import { calcTotal, matchTierPrice, toCents } from '../utils/price'
import { channelInfo, unitNameOf } from '../utils/session'
import { isValidQty } from '../utils/validate'
import { uuid } from '../utils/uuid'
import { apiErrorMessage } from '../utils/errors'
import { toast } from '../utils/feedback'
import { formatMoney } from '../utils/format'

const router = useRouter()

const product = ref<CardProduct | null>(null)
const loadingProduct = ref(false)
const qty = ref(1000)
const qtyInput = ref((1000).toLocaleString('en-US'))
const deliverMode = ref<1 | 2>(1)
const submitting = ref(false)
const error = ref('')

const unitName = computed(() => unitNameOf(channelInfo()) || '本单位')
/** 工会价规则：有 channelType 时只看 1（工会） */
const unionPrices = computed<ProductPrice[]>(() => {
  const all = product.value?.prices ?? []
  const union = all.filter((p) => p.channelType === 1)
  return union.length ? union : all
})
const matched = computed(() => matchTierPrice(qty.value, unionPrices.value))
const total = computed(() => (matched.value ? calcTotal(qty.value, matched.value.price) : ''))
/** '¥93,000.00' → '93,000.00'（¥ 用小号单独渲染） */
const totalNum = computed(() => (total.value ? formatMoney(total.value).replace('¥', '') : ''))

/** 10000 → '1 万'；1500 → '1,500' */
function qtyText(n: number): string {
  return n % 10000 === 0 ? `${n / 10000} 万` : n.toLocaleString()
}

/** 带「张」：'1 万张'、'1,500 张' */
function qtyUnit(n: number): string {
  const s = qtyText(n)
  return s.endsWith('万') ? `${s}张` : `${s} 张`
}

/** 文档默认的阶梯门槛：不足 1 万张高价、1 万张及以上低价（和 matchTierPrice 的默认规则一致） */
const DEFAULT_TIER_QTY = 10000
/** 有哪一档带 minQty / maxQty 区间：有就按区间写档位，没有就按默认门槛写 */
const hasRange = computed(() => unionPrices.value.some((p) => (p.minQty ?? null) !== null || (p.maxQty ?? null) !== null))
const highestCents = computed(() => Math.max(0, ...unionPrices.value.map((p) => toCents(p.price))))

/** 运营在规则上写的备注如果只是重复门槛（「≥10000 张」），就不再单独显示 */
function isThresholdNote(note: string): boolean {
  return /^[≥>≤<]?\s*\d[\d,]*\s*张$/.test(note.trim())
}

/** 阶梯档的大白话：「不足 1 万张」「1 万张及以上」；运营配了区间就按区间写 */
function tierLabel(p: ProductPrice): string {
  const min = p.minQty
  const max = p.maxQty
  if (min != null && max != null) return `${qtyUnit(min)} ~ ${qtyUnit(max)}`
  if (max != null) return `不足 ${qtyUnit(max + 1)}`
  if (min != null) return `${qtyUnit(min)}及以上`
  if (hasRange.value) return (p.note ?? '').trim() // 别的档有区间、这档没有：只能用备注
  return toCents(p.price) === highestCents.value ? `不足 ${qtyUnit(DEFAULT_TIER_QTY)}` : `${qtyUnit(DEFAULT_TIER_QTY)}及以上`
}

/** 备注：有内容且不是重复门槛时，跟在档位后面（「限量 3000 张」「需上传学生证」这类会影响决定） */
function tierNote(p: ProductPrice): string {
  const n = (p.note ?? '').trim()
  return n && !isThresholdNote(n) ? n : ''
}

const STEP = 1000

/** 输入框里的数字：允许带千分位和空格 */
function parseQtyInput(s: string): number {
  const n = Number(s.replace(/[,，\s]/g, ''))
  return s.trim() === '' || !Number.isFinite(n) ? Number.NaN : Math.trunc(n)
}

/** 设定卡量：直接输入允许临时越界（用于提交校验），快捷加减夹在 1~200000 */
function setQty(n: number): void {
  const v = Math.max(1, Math.min(200000, Math.trunc(n)))
  qty.value = Number.isFinite(v) ? v : 1
  qtyInput.value = qty.value.toLocaleString('en-US')
  error.value = ''
}

/** 提交前的卡量：以输入框为准（不夹取），越界时由 submit 拦截 */
function rawQty(): number {
  return parseQtyInput(qtyInput.value)
}

function dec(): void {
  setQty(qty.value - STEP)
}

function inc(): void {
  setQty(qty.value + STEP)
}

/** 直接输入：允许输入过程中的空串，失焦 / 提交时再校正 */
function onQtyInput(): void {
  const n = parseQtyInput(qtyInput.value)
  if (!Number.isNaN(n)) qty.value = n
  error.value = ''
}

/** 进入编辑时去掉千分位，编辑完（失焦）再加回来 */
function onQtyFocus(): void {
  qtyInput.value = String(qty.value)
}

function onQtyBlur(): void {
  setQty(Number(qtyInput.value))
}

async function loadProduct(): Promise<void> {
  loadingProduct.value = true
  try {
    const list = await fetchProducts()
    product.value = Array.isArray(list) && list.length ? list[0] : null
  } catch (e) {
    toast(apiErrorMessage(e, '产品加载失败'))
  } finally {
    loadingProduct.value = false
  }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  error.value = ''
  const n = rawQty()
  if (!Number.isFinite(n) || !isValidQty(n)) {
    error.value = '卡量须为 1~200,000 的整数'
    return
  }
  qty.value = n
  if (!product.value) {
    error.value = '卡产品加载失败，请稍后重试'
    return
  }
  submitting.value = true
  try {
    const res = await createOrder({ cardQty: qty.value, deliverMode: deliverMode.value, requestId: uuid() })
    toast(`团购单已创建：${res?.orderNo ?? ''}`)
    router.replace(`/orders/${res.id}/contract`)
  } catch (e) {
    error.value = apiErrorMessage(e, '提交失败')
  } finally {
    submitting.value = false
  }
}

onMounted(loadProduct)

defineExpose({ loadProduct, submit, setQty, inc, dec, product, qty, deliverMode, matched, total })
</script>

<template>
  <div class="page">
    <PageHeader title="团购下单" />
    <StepBar :current="0" />

    <section class="card">
      <div class="row"><span class="k">采购单位</span><span class="v">{{ unitName }}</span></div>
      <div class="row">
        <span class="k">卡产品</span>
        <span class="v">{{ product?.productName || (loadingProduct ? '加载中…' : '') }}</span>
      </div>
      <div class="row">
        <span class="k">卡量</span>
        <div class="v qty">
          <div class="stepper">
            <button type="button" aria-label="减少卡量" :disabled="qty <= 1" @click="dec">−</button>
            <input v-model="qtyInput" inputmode="numeric" aria-label="卡量" @focus="onQtyFocus" @input="onQtyInput" @blur="onQtyBlur" />
            <button type="button" aria-label="增加卡量" :disabled="qty >= 200000" @click="inc">＋</button>
          </div>
          <div class="muted">步长 1,000，可直接输入</div>
        </div>
      </div>
      <div v-if="product?.benefitDesc" class="row"><span class="k">权益</span><span class="v">{{ product.benefitDesc }}</span></div>
    </section>

    <section class="card">
      <h2 class="ttl">阶梯价</h2>
      <div v-if="unionPrices.length === 0" class="muted">没有可用的价格，请联系运营</div>
      <div
        v-for="p in unionPrices"
        :key="`${p.price}-${p.minQty}-${p.maxQty}`"
        class="tier"
        :class="{ on: matched && matched.price === p.price && matched.minQty === p.minQty && matched.maxQty === p.maxQty }"
      >
        <span class="rd" />
        <span class="tier-body">
          <span>{{ tierLabel(p) }}</span>
          <span v-if="tierNote(p)" class="muted">{{ tierNote(p) }}</span>
        </span>
        <span class="qm">{{ formatMoney(p.price) }} / 张</span>
      </div>
    </section>

    <section class="card">
      <div class="amount-block">
        <span class="muted">订单金额</span>
        <span class="amount"><span class="cur">¥</span>{{ totalNum || '—' }}</span>
        <span class="muted">对公转账，运营确认收款后发放</span>
      </div>
      <div class="row mode-row">
        <span class="k">发放</span>
        <div class="radio-col">
          <button type="button" class="mode" :class="{ on: deliverMode === 1 }" @click="deliverMode = 1">
            <span class="mode-name">兑换码</span>
            <span class="mode-desc">生成兑换码发给职工，职工自己在小程序激活</span>
          </button>
          <button type="button" class="mode" :class="{ on: deliverMode === 2 }" @click="deliverMode = 2">
            <span class="mode-name">名单开卡</span>
            <span class="mode-desc">有完整职工名单时，导入后直接开卡</span>
          </button>
        </div>
      </div>
    </section>

    <p class="muted final-note">最终金额以运营确认的为准</p>
    <div v-if="error" class="form-error" role="alert">{{ error }}</div>

    <div class="dock">
      <button type="button" class="btn-primary" :disabled="submitting" @click="submit">{{ submitting ? '提交中…' : '提交团购单' }}</button>
    </div>
  </div>
</template>

<style scoped>
.qty {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}
.amount-block {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 4px 0 8px;
}
.mode-row {
  flex-wrap: wrap;
}
.mode-row .k {
  flex: 0 0 100%;
  width: 100%;
}
.radio-col {
  flex: 0 0 100%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.mode {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  min-height: 48px;
  padding: 10px 12px;
  border: 1px solid var(--yq-line);
  border-radius: var(--r);
  background: var(--yq-white);
  color: var(--yq-text);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
}
.mode.on {
  border-color: var(--yq-ink);
  background: var(--yq-fill);
}
.mode-name {
  font-size: var(--fs-body);
  font-weight: 600;
  line-height: 1.3;
}
.mode-desc {
  font-size: var(--fs-small);
  line-height: 1.5;
  color: var(--yq-stone);
}
.final-note {
  margin: 0 0 8px;
}
</style>
