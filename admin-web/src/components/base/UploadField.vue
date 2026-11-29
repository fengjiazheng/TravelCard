<script setup lang="ts">
// 文件上传字段（#98 POST /upload）：先取 URL，再随业务接口提交
import { ref } from 'vue'
import { uploadFile, type UploadBizType } from '../../api/upload'
import { showApiError, success } from '../../utils/feedback'

const props = withDefaults(
  defineProps<{
    modelValue?: string | null
    bizType: UploadBizType
    accept?: string
    text?: string
    hint?: string
    disabled?: boolean
  }>(),
  { modelValue: '', accept: 'image/*,.pdf', text: '上传文件', hint: '', disabled: false },
)
const emit = defineEmits<{ (e: 'update:modelValue', v: string): void }>()

const uploading = ref(false)
const fileName = ref('')

/** el-upload 的 before-upload：返回 false 阻止组件自带上传，由这里统一走 POST /upload */
async function beforeUpload(file: File): Promise<boolean> {
  if (uploading.value) return false
  uploading.value = true
  try {
    const res = await uploadFile(file, props.bizType)
    fileName.value = file.name
    emit('update:modelValue', res.url)
    success('上传成功')
  } catch (e) {
    showApiError(e, '上传失败')
  } finally {
    uploading.value = false
  }
  return false
}

function clear(): void {
  fileName.value = ''
  emit('update:modelValue', '')
}
</script>

<template>
  <div class="upload-field">
    <el-upload :show-file-list="false" :accept="accept" :before-upload="beforeUpload" :disabled="disabled || uploading">
      <el-button :loading="uploading" :disabled="disabled">{{ text }}</el-button>
    </el-upload>
    <div v-if="modelValue" class="upload-result">
      <el-link type="primary" :href="modelValue" target="_blank">{{ fileName || modelValue }}</el-link>
      <el-button v-if="!disabled" link type="danger" @click="clear">移除</el-button>
    </div>
    <div v-if="hint" class="muted">{{ hint }}</div>
  </div>
</template>

<style scoped>
.upload-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.upload-result {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  word-break: break-all;
}
</style>
