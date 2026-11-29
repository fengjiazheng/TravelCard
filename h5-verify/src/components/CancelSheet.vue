<script setup lang="ts">
/**
 * 撤销核销弹层（V5）：原因单选（误扫 / 游客未入园 / 设备故障）+ 备注（选填）。
 * 大按钮、大字号，检票员戴手套也能点。
 */
import { computed, ref } from 'vue'
import { CANCEL_REASONS, type CancelReason } from '../api/verify'

const props = defineProps<{ show: boolean; submitting?: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'confirm', payload: { reason: CancelReason; remark: string }): void
}>()

const reason = ref<CancelReason | ''>('')
const remark = ref('')
const error = ref('')

const canSubmit = computed(() => !!reason.value && !props.submitting)

function close(): void {
  if (props.submitting) return
  reset()
  emit('close')
}

function reset(): void {
  reason.value = ''
  remark.value = ''
  error.value = ''
}

function submit(): void {
  if (!canSubmit.value) {
    error.value = '请选择撤销原因'
    return
  }
  emit('confirm', { reason: reason.value as CancelReason, remark: remark.value.trim() })
}

defineExpose({ reset })
</script>

<template>
  <div v-if="show" class="sheet-mask" @click.self="close">
    <div class="sheet" role="dialog" aria-modal="true">
      <h3 class="sheet-title">撤销核销</h3>
      <p class="muted">仅可撤销本人 10 分钟内的记录；撤销后不计入结算。</p>
      <div class="reasons">
        <button
          v-for="r in CANCEL_REASONS"
          :key="r.value"
          type="button"
          class="reason"
          :class="{ on: reason === r.value }"
          @click="reason = r.value"
        >
          {{ r.label }}
        </button>
      </div>
      <div class="field" style="margin-top: 12px">
        <label for="cancel-remark">备注（选填）</label>
        <textarea id="cancel-remark" v-model="remark" maxlength="100" placeholder="如：扫到下一位游客的码" />
      </div>
      <div v-if="error" class="form-error">{{ error }}</div>
      <div class="sheet-actions">
        <button class="btn-ghost" :disabled="submitting" @click="close">取消</button>
        <button class="btn-danger" :disabled="submitting" @click="submit">
          {{ submitting ? '提交中…' : '确认撤销' }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.sheet-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  background: rgba(0, 0, 0, 0.55);
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.sheet {
  width: 100%;
  background: #fff;
  border-radius: 16px 16px 0 0;
  padding: 18px 16px calc(18px + env(safe-area-inset-bottom));
}
.sheet-title {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 900;
  color: var(--yq-text);
}
.reasons {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}
.reason {
  min-height: 52px;
  font-size: 17px;
  font-weight: 700;
  text-align: left;
  padding: 0 14px;
  border-radius: 8px;
  border: 2px solid #cfd8e0;
  background: #fff;
  color: var(--yq-text);
}
.reason.on {
  border-color: var(--yq-blue);
  background: #e3f0fd;
  color: var(--yq-deep);
}
.sheet-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-top: 14px;
}
</style>
