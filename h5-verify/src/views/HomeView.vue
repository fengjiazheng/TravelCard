<script setup lang="ts">
// V2 核销首页（文档 4.2 V2）：扫码 / 手输入口、快捷入口、今日概览（只显示次数，不含金额）
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import ScanPanel from '../components/ScanPanel.vue'
import type { CameraErrorKind } from '../components/ScanPanel.vue'
import { fetchStats, type VerifyStats } from '../api/verify'
import { createDefaultDecoder, isBarcodeDetectorSupported, parseQrPayload, type QrDecoder } from '../utils/qr'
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

// 默认解码器：浏览器原生 BarcodeDetector（不加依赖）；不支持时引导手输
const decoder: QrDecoder | null = isBarcodeDetectorSupported() ? createDefaultDecoder() : null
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
  toast('对准游客屏幕上的二维码')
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
    <PageHeader :title="merchantName" :back="false" />

    <div class="card banner">
      <div class="banner-top">
        <div>
          <div class="who">{{ realName || '核销员' }} <span class="tag">{{ roleText }}</span></div>
          <div class="muted">操作只有两步：扫码 → 确认</div>
        </div>
        <div class="clock">{{ clock }}</div>
      </div>
    </div>

    <button class="btn-primary btn-big scan-btn" :disabled="busy" @click="openScan">
      <span class="scan-icon">▣</span> 扫码核销
    </button>
    <button class="btn-ghost manual-btn" :disabled="busy" @click="go('/manual')">手输卡号</button>
    <div class="muted center">游客手机无信号时使用</div>

    <div class="grid-3 quick">
      <div class="tile" @click="go('/records')">当日记录</div>
      <div class="tile" @click="go('/stats')">统计</div>
      <div v-if="showSettle" class="tile" @click="go('/settle')">结算对账</div>
    </div>

    <div class="card">
      <div class="ttl">今日概览</div>
      <div class="row"><span class="k">已核销</span><span class="v">{{ stats?.todayCount ?? '—' }} 笔</span></div>
      <div class="row"><span class="k">已撤销</span><span class="v">{{ stats?.todayCancelled ?? '—' }} 笔</span></div>
      <div class="row"><span class="k">本月累计</span><span class="v">{{ stats?.monthCount ?? '—' }} 笔</span></div>
    </div>

    <div class="note">断网兜底：请求 3 秒超时会提示「记录卡号后 4 位与时间」，不提供离线放行，次日由运营在后台补录。</div>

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
    <div v-if="hint && scanning" class="hint-bar">对准游客屏幕上的二维码</div>
  </div>
</template>

<style scoped>
.banner {
  background: linear-gradient(135deg, #e3f0fd, #f5f9ff);
  border-color: #cfe3f9;
}
.banner-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.who {
  font-size: 18px;
  font-weight: 800;
  display: flex;
  align-items: center;
  gap: 8px;
}
.clock {
  font-size: 15px;
  font-variant-numeric: tabular-nums;
  color: var(--yq-deep);
  font-weight: 700;
}
.scan-btn {
  margin: 4px 0 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
}
.scan-icon {
  font-size: 26px;
  line-height: 1;
}
.manual-btn {
  margin-bottom: 4px;
}
.center {
  text-align: center;
  margin: 4px 0 12px;
  font-size: 13px;
}
.quick {
  margin-bottom: 10px;
}
.hint-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: calc(120px + env(safe-area-inset-bottom));
  text-align: center;
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  pointer-events: none;
}
</style>
