<script setup lang="ts">
// 团购单卡片（G0a）：单号、状态、卡产品 × 卡量、金额（招牌数字）、单价、收款方式、发放方式；
// 每张单只给一个下一步主动作（orderActions 里 primary 的那个），其余次要动作排在后面。
import { computed } from 'vue'
import type { ChannelOrder } from '../api/order'
import { formatDateTime, formatMoney } from '../utils/format'
import { deliverModeText, orderActions, orderStatusTagClass, orderStatusText, payStatusText } from '../utils/status'

const props = defineProps<{ order: ChannelOrder }>()
const emit = defineEmits<{ (e: 'action', key: string, order: ChannelOrder): void }>()

const actions = computed(() => orderActions(props.order))
/** 主动作：orderActions 标了 primary 的；没标就取第一个 */
const primary = computed(() => actions.value.find((a) => a.primary) ?? actions.value[0] ?? null)
const secondary = computed(() => actions.value.filter((a) => a !== primary.value))

function productName(o: ChannelOrder): string {
  return o.productName || '文旅权益年卡'
}

/** '¥1,760,000.00' → '1,760,000.00'（¥ 用小号单独渲染） */
function amountNum(v: string | number | null | undefined): string {
  return formatMoney(v).replace('¥', '')
}
</script>

<template>
  <article class="card order-card">
    <div class="order-head">
      <span class="order-no num">{{ order.orderNo }}</span>
      <span class="tag" :class="orderStatusTagClass(order.status)">{{ orderStatusText(order.status, order.statusName) }}</span>
    </div>
    <div class="order-title">{{ productName(order) }} × <span class="num">{{ order.cardQty?.toLocaleString() }}</span> 张</div>
    <div class="order-amount">
      <span class="amount"><span class="cur">¥</span>{{ amountNum(order.totalAmount) }}</span>
      <span class="muted">{{ formatDateTime(order.createTime) }}</span>
    </div>
    <div class="order-rows">
      <div v-if="order.unitPrice" class="row"><span class="k">单价</span><span class="v num">{{ formatMoney(order.unitPrice) }} / 张</span></div>
      <div v-if="order.payStatus !== undefined" class="row"><span class="k">收款</span><span class="v">对公转账，{{ payStatusText(order.payStatus) }}</span></div>
      <div class="row">
        <span class="k">发放</span>
        <span class="v">{{ deliverModeText(order.deliverMode) }}<span v-if="order.deliverMode === 1 && order.activatedCount !== undefined" class="muted">，已激活 <span class="num">{{ order.activatedCount.toLocaleString() }}</span></span></span>
      </div>
    </div>
    <div v-if="primary" class="order-actions">
      <button type="button" class="btn-primary" @click="emit('action', primary.key, order)">{{ primary.label }}</button>
      <div v-if="secondary.length" class="btnrow">
        <button v-for="a in secondary" :key="a.key" type="button" class="btn-ghost" @click="emit('action', a.key, order)">{{ a.label }}</button>
      </div>
    </div>
    <div v-else class="muted order-readonly">已取消，不能操作</div>
  </article>
</template>

<style scoped>
.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.order-no {
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--yq-text);
  word-break: break-all;
}
.order-title {
  margin-top: 8px;
  font-size: var(--fs-body);
  line-height: 1.4;
  color: var(--yq-text-2);
}
.order-amount {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 12px;
  margin: 4px 0 8px;
}
.order-rows {
  margin: 0 -16px;
  padding: 0 16px;
}
.order-actions {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.order-readonly {
  margin-top: 12px;
}
</style>
