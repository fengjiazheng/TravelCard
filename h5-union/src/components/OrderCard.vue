<script setup lang="ts">
// 团购单卡片（G0a）：单号、时间、卡产品 × 卡量、单价、金额、状态、发放模式、按状态的操作
import { computed } from 'vue'
import type { ChannelOrder } from '../api/order'
import { formatDateTime, formatMoney } from '../utils/format'
import { deliverModeText, orderActions, orderStatusTagClass, orderStatusText, payStatusText } from '../utils/status'

const props = defineProps<{ order: ChannelOrder }>()
const emit = defineEmits<{ (e: 'action', key: string, order: ChannelOrder): void }>()

const actions = computed(() => orderActions(props.order))

function productName(o: ChannelOrder): string {
  return o.productName || '文旅权益年卡'
}
</script>

<template>
  <div class="card order-card">
    <div class="order-head">
      <div>
        <div class="order-no">{{ order.orderNo }}</div>
        <div class="muted">{{ formatDateTime(order.createTime) }}</div>
      </div>
      <span class="tag" :class="orderStatusTagClass(order.status)">{{ orderStatusText(order.status, order.statusName) }}</span>
    </div>
    <div class="row"><span class="k">卡产品</span><span class="v">{{ productName(order) }} × {{ order.cardQty?.toLocaleString() }} 张</span></div>
    <div class="row"><span class="k">单价</span><span class="v">{{ order.unitPrice ? formatMoney(order.unitPrice) : '—' }}</span></div>
    <div class="row">
      <span class="k">金额</span>
      <span class="v">
        <b>{{ formatMoney(order.totalAmount) }}</b>
        <small v-if="order.payStatus !== undefined" class="muted"> · 对公转账（{{ payStatusText(order.payStatus) }}）</small>
      </span>
    </div>
    <div class="row">
      <span class="k">发放</span>
      <span class="v">{{ deliverModeText(order.deliverMode) }}<small v-if="order.deliverMode === 1 && order.activatedCount !== undefined" class="muted"> · 已激活 {{ order.activatedCount.toLocaleString() }}</small></span>
    </div>
    <div v-if="actions.length" class="order-actions">
      <button
        v-for="a in actions"
        :key="a.key"
        type="button"
        class="btn-sm"
        :class="{ ghost: !a.primary }"
        @click="emit('action', a.key, order)"
      >
        {{ a.label }}
      </button>
    </div>
    <div v-else class="muted order-readonly">已取消 · 只读</div>
  </div>
</template>

<style scoped>
.order-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 4px;
}
.order-no {
  font-size: 16px;
  font-weight: 800;
  color: var(--yq-deep);
}
.order-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.order-actions .btn-sm {
  flex: 1;
  min-width: 96px;
}
.order-readonly {
  margin-top: 8px;
}
</style>
