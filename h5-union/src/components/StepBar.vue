<script setup lang="ts">
// 团购流程步骤条（原型 GSTEPS）：团购下单 → 合同发票 → 款项确认 → 发放 → 进度对账
withDefaults(defineProps<{ current: number; mode?: string }>(), { mode: '' })

const STEPS = ['团购下单', '合同发票', '款项确认', '发放', '进度对账']
</script>

<template>
  <van-steps :active="current" active-color="#1565c0" class="step-bar">
    <van-step v-for="(s, i) in STEPS" :key="s">
      {{ s }}<b v-if="i === current && mode" class="mode">（{{ mode }}）</b>
    </van-step>
  </van-steps>
</template>

<style scoped>
.step-bar {
  margin-bottom: 10px;
  border-radius: 9px;
}
.mode {
  font-weight: 400;
  font-size: 11px;
  color: #78909c;
}
</style>
