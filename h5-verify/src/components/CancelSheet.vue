<script setup lang="ts">
/**
 * 撤销核销弹层（V5）：原因单选（误扫 / 游客未入园 / 设备故障）+ 备注（可不填）。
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
    <div class="sheet" role="dialog" aria-modal="true" aria-label="撤销核销">
      <h3 class="sheet-title">撤销核销</h3>
      <div class="reasons">
        <button
          v-for="r in CANCEL_REASONS"
          :key="r.value"
          type="button"
          class="reason"
          :class="{ on: reason === r.value }"
          :aria-pressed="reason === r.value"
          @click="reason = r.value"
        >
          {{ r.label }}
        </button>
      </div>
      <div class="field" style="margin-top: 12px">
        <label for="cancel-remark">备注</label>
        <textarea id="cancel-remark" v-model="remark" maxlength="100" placeholder="可不填，如：扫到下一位游客的码" />
      </div>
      <div v-if="error" class="form-error" role="alert">{{ error }}</div>
      <div class="sheet-actions">
        <button type="button" class="btn-ghost" :disabled="submitting" @click="close">取消</button>
        <button type="button" class="btn-danger" :disabled="submitting" @click="submit">
          {{ submitting ? '撤销中' : '确认撤销' }}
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
  display: flex;
  align-items: flex-end;
  justify-content: center;
  background: rgba(28, 47, 54, 0.55);
}
.sheet {
  width: 100%;
  max-width: var(--content-max);
  padding: 20px 16px calc(20px + env(safe-area-inset-bottom));
  border-radius: var(--radius) var(--radius) 0 0;
  background: var(--yq-white);
}
.sheet-title {
  margin: 0 0 4px;
  font-size: var(--fs-h2);
  font-weight: 600;
  line-height: 1.3;
  color: var(--yq-text);
}
.reasons {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}
.reason {
  min-height: 56px;
  padding: 0 14px;
  border: 1px solid var(--yq-line);
  border-radius: var(--radius);
  background: var(--yq-white);
  color: var(--yq-text);
  font-size: var(--fs-body);
  font-weight: 600;
  text-align: left;
}
.reason.on {
  border-color: var(--yq-ink);
  background: var(--yq-fill);
}
.sheet-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 14px;
}
</style>
