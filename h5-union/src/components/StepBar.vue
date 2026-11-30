<script setup lang="ts">
// 团购流程进度（原型 GSTEPS）：团购下单 → 合同发票 → 款项确认 → 发放 → 进度对账。
// 顶部一行「第 N 步」加当前步名，下面五个点：做完的石青实心带对勾、当前的石青描边、没到的灰色；
// 480px 以下只给当前步显示名字、其余只显示点（全称放不下）；480px 起全部显示。步数与当前步由调用方传入，不在这里改。
withDefaults(defineProps<{ current: number; mode?: string }>(), { mode: '' })

const STEPS = ['团购下单', '合同发票', '款项确认', '发放', '进度对账']

/** 发放步按发放模式写清楚是「发兑换码」还是「开卡」 */
function stepName(i: number, mode: string): string {
  if (i === 3 && mode) return mode.indexOf('A') >= 0 ? '发放兑换码' : '名单开卡'
  return STEPS[i] ?? ''
}
</script>

<template>
  <nav class="steps-bar" aria-label="团购进度">
    <div class="steps-head">
      <span class="steps-now num">第 {{ current + 1 }} 步</span>
      <span class="steps-name">{{ stepName(current, mode) }}</span>
    </div>
    <ol class="steps-track">
      <li v-for="(s, i) in STEPS" :key="s" class="step" :class="{ done: i < current, now: i === current }" :aria-current="i === current ? 'step' : undefined">
        <span class="dot" aria-hidden="true">
          <svg v-if="i < current" class="check" viewBox="0 0 12 12" width="10" height="10"><path d="M2 6.2 4.8 9 10 3.4" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" /></svg>
        </span>
        <span class="label">{{ stepName(i, mode) }}</span>
      </li>
    </ol>
  </nav>
</template>

<style scoped>
.steps-bar {
  padding: 12px 16px 14px;
  margin-bottom: 12px;
  background: var(--yq-white);
  border-radius: var(--r);
}
.steps-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 12px;
}
.steps-now {
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--yq-text-3);
}
.steps-name {
  font-size: var(--fs-h2);
  font-weight: 600;
  color: var(--yq-text);
}
.steps-track {
  display: flex;
  margin: 0;
  padding: 0;
  list-style: none;
}
.step {
  position: relative;
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  text-align: center;
}
/* 连接线：左右各半，做完的段是石青 */
.step::before,
.step::after {
  content: '';
  position: absolute;
  top: 9px;
  height: 2px;
  width: 50%;
  background: var(--yq-line-2);
}
.step::before {
  left: 0;
}
.step::after {
  right: 0;
}
.step:first-child::before,
.step:last-child::after {
  display: none;
}
.step.done::before,
.step.done::after,
.step.now::before {
  background: var(--yq-ink);
}
.dot {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--yq-line);
}
.done .dot {
  background: var(--yq-ink);
}
.now .dot {
  background: var(--yq-white);
  border: 2px solid var(--yq-ink);
}
.step:not(.done):not(.now) .dot {
  width: 12px;
  height: 12px;
  margin: 4px 0;
}
.label {
  font-size: var(--fs-small);
  line-height: 1.3;
  color: var(--yq-text-3);
  white-space: nowrap;
}
.done .label,
.now .label {
  color: var(--yq-text);
  font-weight: 600;
}
/* 480px 以下五个全称放不下：轨道只画点，当前步的名字由上面一行「第 N 步 步名」给出；480px 起轨道显示全部名字 */
@media (max-width: 479px) {
  .step .label {
    display: none;
  }
}
@media (min-width: 480px) {
  .steps-name {
    display: none;
  }
}
</style>
