<script setup lang="ts">
// G1 团购下单（文档 4.3 G1）：#2 取第一个上架产品与工会价；卡量 1~200,000；阶梯价自动匹配并高亮；#41 先存草稿 → G2
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import StepBar from '../components/StepBar.vue'
import { createOrder, fetchProducts, type CardProduct, type ProductPrice } from '../api/order'
import { calcTotal, matchTierPrice, tierText } from '../utils/price'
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
const qtyInput = ref('1000')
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

const STEP = 1000

/** 设定卡量：直接输入允许临时越界（用于提交校验），快捷加减夹在 1~200000 */
function setQty(n: number): void {
  const v = Math.max(1, Math.min(200000, Math.trunc(n)))
  qty.value = Number.isFinite(v) ? v : 1
  qtyInput.value = String(qty.value)
  error.value = ''
}

/** 提交前的卡量：以输入框为准（不夹取），越界时由 submit 拦截 */
function rawQty(): number {
  const n = Number(qtyInput.value)
  return Number.isFinite(n) ? Math.trunc(n) : Number.NaN
}

function dec(): void {
  setQty(qty.value - STEP)
}

function inc(): void {
  setQty(qty.value + STEP)
}

/** 直接输入：允许输入过程中的空串，失焦 / 提交时再校正 */
function onQtyInput(): void {
  const n = Number(qtyInput.value)
  if (qtyInput.value !== '' && Number.isFinite(n)) qty.value = Math.trunc(n)
  error.value = ''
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
    <PageHeader title="工会团购下单" />
    <StepBar :current="0" />

    <div class="card">
      <div v-if="loadingProduct" class="muted" style="text-align: center; padding: 8px 0">卡产品加载中…</div>
      <div class="row"><span class="k">采购单位</span><span class="v">{{ unitName }}</span></div>
      <div class="row"><span class="k">卡产品</span><span class="v">{{ product?.productName || '—' }}</span></div>
      <div class="row" style="align-items: flex-start">
        <span class="k" style="padding-top: 12px">卡量</span>
        <div>
          <div class="stepper">
            <button type="button" aria-label="减少卡量" :disabled="qty <= 1" @click="dec">−</button>
            <input v-model="qtyInput" inputmode="numeric" aria-label="卡量" @input="onQtyInput" @blur="onQtyBlur" />
            <button type="button" aria-label="增加卡量" :disabled="qty >= 200000" @click="inc">＋</button>
          </div>
          <div class="muted" style="text-align: right; margin-top: 4px">张（步长 1,000，可直接输入）</div>
        </div>
      </div>
      <div v-if="product?.benefitDesc" class="row"><span class="k">权益说明</span><span class="v">{{ product.benefitDesc }}</span></div>
    </div>

    <div class="card">
      <div class="ttl">阶梯价（系统自动匹配）</div>
      <div v-if="unionPrices.length === 0" class="muted">暂无价格规则</div>
      <div v-for="p in unionPrices" :key="`${p.price}-${p.minQty}-${p.maxQty}`" class="tier" :class="{ on: matched && matched.price === p.price && matched.minQty === p.minQty && matched.maxQty === p.maxQty }">
        <span class="rd" />
        <span>{{ p.note || tierText(p) }}</span>
        <span class="qm">{{ formatMoney(p.price) }} / 张</span>
      </div>
    </div>

    <div class="card">
      <div class="row"><span class="k">订单金额</span><span class="v" style="font-size: 22px; color: var(--yq-red)">{{ total ? formatMoney(total) : '—' }}</span></div>
      <div class="row"><span class="k">收款方式</span><span class="v">对公转账 · 后台确认</span></div>
      <div class="row" style="align-items: flex-start">
        <span class="k" style="padding-top: 12px">发放模式</span>
        <div class="radio-row" style="flex: 1">
          <button type="button" :class="{ on: deliverMode === 1 }" @click="deliverMode = 1">兑换码（主推）</button>
          <button type="button" :class="{ on: deliverMode === 2 }" @click="deliverMode = 2">名单批量开卡</button>
        </div>
      </div>
    </div>

    <div class="note">不足 1 万张按 93 元档，1 万张及以上按 88 元档；系统按阶梯价自动算总价（最终以服务端复核为准），线下确认后后台手工开卡或生成兑换码。兑换码有效期自领取日起算，名单开卡有效期自开卡日起算。</div>
    <div v-if="error" class="form-error">{{ error }}</div>

    <div class="dock">
      <button class="btn-primary btn-big" :disabled="submitting" @click="submit">{{ submitting ? '提交中…' : '提交团购单' }}</button>
    </div>
  </div>
</template>
