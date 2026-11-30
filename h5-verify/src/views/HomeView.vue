<script setup lang="ts">
// V2 核销首页：扫码 / 手输入口、当日记录 / 统计 / 结算对账、今日概览（只有次数，不含金额）
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import ScanPanel from '../components/ScanPanel.vue'
import type { CameraErrorKind } from '../components/ScanPanel.vue'
import { fetchStats, type VerifyStats } from '../api/verify'
import { createDefaultDecoder, parseQrPayload, type QrDecoder } from '../utils/qr'
import { useCardLookup } from '../composables/useCardLookup'
import { isAdmin, loginInfo } from '../utils/session'
import { verifyRoleText } from '../utils/verify-status'
import { confirmDialog, toast } from '../utils/feedback'
import { nowText } from '../utils/format'

const router = useRouter()
const info = loginInfo()
const merchantName = computed(() => info.merchantName || '景区核销端')
const realName = computed(() => info.realName || '')
const roleText = computed(() => verifyRoleText(info.role))
const showSettle = computed(() => isAdmin())

const clock = ref(nowText())
let clockTimer: ReturnType<typeof setInterval> | null = null

const stats = ref<VerifyStats | null>(null)
const scanning = ref(false)
const hint = ref(false)

// 默认解码器：原生 BarcodeDetector 可用就用原生，否则 jsQR 兜底（iOS 微信 / Safari）；两者都没有才引导手输
const decoder: QrDecoder | null = createDefaultDecoder()
const { busy, lookup } = useCardLookup()

function go(path: string): void {
  router.push(path)
}

function openScan(): void {
  if (!decoder) {
    confirmDialog('无法扫码', '当前浏览器不支持扫码，请改用手输卡号', '手输卡号', '关闭').then((ok) => {
      if (ok) go('/manual')
    })
    return
  }
  hint.value = false
  scanning.value = true
}

function closeScan(): void {
  scanning.value = false
}

function onDecoded(text: string): void {
  scanning.value = false
  const payload = parseQrPayload(text)
  if (!payload) {
    toast('二维码无法识别，请扫描游客的动态码')
    return
  }
  lookup('scan', payload.cardNo, payload.dynamicCode)
}

function onScanHint(): void {
  hint.value = true
}

function onCameraError(kind: CameraErrorKind): void {
  scanning.value = false
  const message =
    kind === 'denied'
      ? '摄像头权限被拒绝。请在浏览器设置中允许访问摄像头，或改用手输卡号'
      : kind === 'notfound'
        ? '未检测到摄像头，请改用手输卡号'
        : '摄像头启动失败，请改用手输卡号'
  confirmDialog('无法扫码', message, '手输卡号', '关闭').then((ok) => {
    if (ok) go('/manual')
  })
}

function onUnsupported(): void {
  scanning.value = false
  confirmDialog('无法扫码', '当前浏览器不支持扫码，请改用手输卡号', '手输卡号', '关闭').then((ok) => {
    if (ok) go('/manual')
  })
}

function toManual(): void {
  scanning.value = false
  go('/manual')
}

async function loadStats(): Promise<void> {
  try {
    stats.value = await fetchStats()
  } catch {
    // 概览加载失败不阻塞核销，保留空值
    stats.value = null
  }
}

onMounted(() => {
  clockTimer = setInterval(() => {
    clock.value = nowText()
  }, 1000)
  loadStats()
})

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
})

defineExpose({ openScan, onDecoded, loadStats })
</script>

<template>
  <div class="page home">
    <PageHeader :title="merchantName" :back="false" left-title>
      <template #right><span class="clock num">{{ clock }}</span></template>
      <template #sub>
        <span>{{ realName || '核销员' }}</span>
        <span class="sub-role">{{ roleText }}</span>
      </template>
    </PageHeader>

    <button type="button" class="btn-primary btn-big scan-btn" :disabled="busy" @click="openScan">
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path
          d="M3 8V5a2 2 0 0 1 2-2h3M16 3h3a2 2 0 0 1 2 2v3M21 16v3a2 2 0 0 1-2 2h-3M8 21H5a2 2 0 0 1-2-2v-3M3 12h18"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </svg>
      扫码核销
    </button>
    <button type="button" class="btn-ghost manual-btn" :disabled="busy" @click="go('/manual')">手输卡号</button>
    <p class="hint center manual-hint">游客手机没信号时用</p>

    <div class="entries" :class="{ three: showSettle }">
      <button type="button" class="entry" @click="go('/records')">当日记录</button>
      <button type="button" class="entry" @click="go('/stats')">统计</button>
      <button v-if="showSettle" type="button" class="entry" @click="go('/settle')">结算对账</button>
    </div>

    <div class="nums">
      <div><b class="num">{{ stats?.todayCount ?? '—' }}</b><small>今日已核销</small></div>
      <div><b class="num">{{ stats?.todayCancelled ?? '—' }}</b><small>今日已撤销</small></div>
      <div><b class="num">{{ stats?.monthCount ?? '—' }}</b><small>本月核销</small></div>
    </div>

    <ScanPanel
      v-if="scanning"
      :decoder="decoder"
      @decoded="onDecoded"
      @unsupported="onUnsupported"
      @camera-error="onCameraError"
      @hint="onScanHint"
      @manual="toManual"
      @close="closeScan"
    />
    <div v-if="hint && scanning" class="hint-bar">对准游客手机上的动态码</div>
  </div>
</template>

<style scoped>
.scan-btn {
  margin: 4px 0 12px;
}
.manual-btn {
  margin-bottom: 8px;
}
.manual-hint {
  margin: 0 0 16px;
}
.hint-bar {
  position: fixed;
  left: var(--page-pad);
  right: var(--page-pad);
  bottom: calc(120px + env(safe-area-inset-bottom));
  padding: 12px 16px;
  border-radius: var(--radius);
  background: rgba(28, 47, 54, 0.92);
  color: var(--yq-white);
  font-size: var(--fs-body);
  text-align: center;
  pointer-events: none;
}
</style>
