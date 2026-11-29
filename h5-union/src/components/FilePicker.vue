<script setup lang="ts">
/**
 * 文件选择器：选文件 → 前端校验类型与大小 → 抛给父组件（父组件决定上传 / 导入）。
 * 不用 el-upload / van-uploader 的自动上传，流程可控、便于单测。
 */
import { ref } from 'vue'
import { fileSizeText } from '../utils/download'

const props = withDefaults(
  defineProps<{
    accept?: string
    /** 最大字节数；0 为不限制 */
    maxSize?: number
    text?: string
    hint?: string
    disabled?: boolean
  }>(),
  { accept: '.pdf,.png,.jpg,.jpeg', maxSize: 20 * 1024 * 1024, text: '选择文件', hint: '', disabled: false },
)
const emit = defineEmits<{ (e: 'file', file: File): void; (e: 'error', message: string): void }>()

const input = ref<HTMLInputElement | null>(null)
const error = ref('')
const pickedName = ref('')

function pick(): void {
  if (props.disabled) return
  input.value?.click()
}

/** 校验：扩展名在 accept 内、大小不超过 maxSize */
function validate(file: File): string {
  const ext = '.' + (file.name.split('.').pop() ?? '').toLowerCase()
  const allowed = props.accept
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean)
  if (allowed.length && !allowed.includes(ext)) return `只支持 ${props.accept} 格式的文件`
  if (props.maxSize > 0 && file.size > props.maxSize) return `文件不能超过 ${fileSizeText(props.maxSize)}`
  return ''
}

function onChange(e: Event): void {
  const el = e.target as HTMLInputElement
  const file = el.files?.[0]
  el.value = ''
  if (!file) return
  const msg = validate(file)
  error.value = msg
  if (msg) {
    emit('error', msg)
    return
  }
  pickedName.value = `${file.name}（${fileSizeText(file.size)}）`
  emit('file', file)
}
</script>

<template>
  <div class="file-picker">
    <input ref="input" type="file" :accept="accept" style="display: none" @change="onChange" />
    <button type="button" class="btn-sm ghost" :disabled="disabled" @click="pick">{{ text }}</button>
    <div v-if="pickedName" class="muted picked">已选择：{{ pickedName }}</div>
    <div v-if="error" class="form-error">{{ error }}</div>
    <div v-if="hint" class="muted">{{ hint }}</div>
  </div>
</template>

<style scoped>
.file-picker {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: flex-start;
}
.picked {
  word-break: break-all;
}
.form-error {
  color: var(--yq-red);
  font-size: 13px;
}
</style>
