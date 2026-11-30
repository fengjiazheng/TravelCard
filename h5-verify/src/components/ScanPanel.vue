<script setup lang="ts">
/**
 * 扫码面板（V2）：getUserMedia 取景 → 定时抓帧到 canvas → 交给注入的解码器（qr.ts 约定的 QrDecoder）。
 * 原生 BarcodeDetector 每 250ms 取一帧；jsQR 兜底（iOS）每 150ms 取一帧，帧缩到 480px 宽以内，别把手机拖慢。
 * 识别成功或组件卸载时必须停止取景（停掉所有 track）。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { decoderKind, type QrDecoder } from '../utils/qr'

export type CameraErrorKind = 'denied' | 'notfound' | 'other'

/** jsQR 兜底时的取帧间隔与帧宽上限 */
const JSQR_INTERVAL_MS = 150
const NATIVE_INTERVAL_MS = 250
const JSQR_MAX_WIDTH = 480

const props = withDefaults(defineProps<{ decoder: QrDecoder | null; hintAfter?: number }>(), { hintAfter: 10000 })
const emit = defineEmits<{
  (e: 'decoded', text: string): void
  (e: 'unsupported'): void
  (e: 'camera-error', kind: CameraErrorKind): void
  (e: 'hint'): void
  (e: 'manual'): void
  (e: 'close'): void
}>()

const video = ref<HTMLVideoElement | null>(null)
const canvas = ref<HTMLCanvasElement | null>(null)
const status = ref<'starting' | 'scanning' | 'stopped'>('starting')

/** 深色取景面上只留一句提示 */
const tip = computed(() => (status.value === 'starting' ? '正在启动摄像头' : '将动态码放入框内'))

const usingJsQr = computed(() => decoderKind(props.decoder) === 'jsqr')

let stream: MediaStream | null = null
let timer: ReturnType<typeof setInterval> | null = null
let hintTimer: ReturnType<typeof setTimeout> | null = null
let busy = false

async function start(): Promise<void> {
  if (!props.decoder) {
    emit('unsupported')
    return
  }
  // jsQR 档位的库是异步加载的：加载失败（弱网）就按「不支持扫码」处理，页面引导手输
  if (props.decoder.ready) {
    void props.decoder.ready.then((ok) => {
      if (!ok) {
        stop()
        emit('unsupported')
      }
    })
  }
  const md = navigator.mediaDevices
  if (!md || typeof md.getUserMedia !== 'function') {
    emit('unsupported')
    return
  }
  try {
    stream = await md.getUserMedia({
      video: { facingMode: 'environment', width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false,
    })
    // 申请摄像头期间组件已被停掉（卸载，或 jsQR 加载失败）：拿到流也要立刻放掉，不能继续取帧
    if (status.value === 'stopped') {
      stream.getTracks().forEach((t) => t.stop())
      stream = null
      return
    }
  } catch (e) {
    const name = (e as { name?: string } | null)?.name
    emit('camera-error', name === 'NotAllowedError' || name === 'SecurityError' ? 'denied' : name === 'NotFoundError' ? 'notfound' : 'other')
    return
  }
  const v = video.value
  if (!v) {
    stop()
    return
  }
  v.srcObject = stream
  try {
    await v.play()
  } catch {
    /* 自动播放被拦：video 是 muted 的，通常不会走到这里 */
  }
  status.value = 'scanning'
  timer = setInterval(capture, usingJsQr.value ? JSQR_INTERVAL_MS : NATIVE_INTERVAL_MS)
  hintTimer = setTimeout(() => emit('hint'), props.hintAfter)
}

async function capture(): Promise<void> {
  if (busy) return
  const v = video.value
  const c = canvas.value
  if (!v || !c || !props.decoder || v.readyState < 2) return
  const vw = v.videoWidth
  const vh = v.videoHeight
  if (!vw || !vh) return
  busy = true
  try {
    // jsQR 兜底时缩小帧：480px 宽足够识别动态码，算得快
    const scale = usingJsQr.value ? Math.min(1, JSQR_MAX_WIDTH / vw) : 1
    const w = Math.max(1, Math.round(vw * scale))
    const h = Math.max(1, Math.round(vh * scale))
    c.width = w
    c.height = h
    const ctx = c.getContext('2d')
    if (!ctx) return
    ctx.drawImage(v, 0, 0, w, h)
    const data = ctx.getImageData(0, 0, w, h)
    const text = await props.decoder(data)
    if (text) {
      stop()
      emit('decoded', text)
    }
  } catch {
    /* 单帧失败忽略 */
  } finally {
    busy = false
  }
}

function stop(): void {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  if (hintTimer) {
    clearTimeout(hintTimer)
    hintTimer = null
  }
  stream?.getTracks().forEach((t) => t.stop())
  stream = null
  status.value = 'stopped'
}

function close(): void {
  stop()
  emit('close')
}

function toManual(): void {
  stop()
  emit('manual')
}

onMounted(start)
onBeforeUnmount(stop)

defineExpose({ stop })
</script>

<template>
  <div class="scan-mask on-dark" role="dialog" aria-label="扫码">
    <div class="scan-box">
      <div class="scan-view">
        <video ref="video" playsinline muted autoplay class="scan-video" />
        <canvas ref="canvas" class="scan-canvas" />
        <div class="scan-frame" aria-hidden="true"><i /><i /><i /><i /></div>
      </div>
      <p class="scan-tip">{{ tip }}</p>
      <div class="scan-actions">
        <button type="button" class="scan-btn" @click="close">关闭</button>
        <button type="button" class="scan-btn" @click="toManual">手输卡号</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.scan-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(13, 20, 22, 0.94);
}
.scan-box {
  position: relative;
  width: 100%;
  max-width: 420px;
  padding: 16px;
}
.scan-view {
  position: relative;
  width: 100%;
  aspect-ratio: 3 / 4;
}
.scan-video {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  background: #000;
}
.scan-canvas {
  display: none;
}
/* 取景框：摄像头画面上的四个白色角框 */
.scan-frame {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 72%;
  aspect-ratio: 1;
  transform: translate(-50%, -50%);
  pointer-events: none;
}
.scan-frame i {
  position: absolute;
  width: 32px;
  height: 32px;
  border: 0 solid #fff;
}
.scan-frame i:nth-child(1) {
  left: 0;
  top: 0;
  border-left-width: 3px;
  border-top-width: 3px;
}
.scan-frame i:nth-child(2) {
  right: 0;
  top: 0;
  border-right-width: 3px;
  border-top-width: 3px;
}
.scan-frame i:nth-child(3) {
  left: 0;
  bottom: 0;
  border-left-width: 3px;
  border-bottom-width: 3px;
}
.scan-frame i:nth-child(4) {
  right: 0;
  bottom: 0;
  border-right-width: 3px;
  border-bottom-width: 3px;
}
.scan-tip {
  margin: 16px 0;
  font-size: var(--fs-body);
  line-height: 1.5;
  text-align: center;
  color: #fff;
}
.scan-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.scan-btn {
  min-height: var(--tap-main);
  border: 1px solid rgba(255, 255, 255, 0.7);
  border-radius: var(--radius);
  background: transparent;
  color: #fff;
  font-size: var(--fs-body);
  font-weight: 600;
}
.scan-btn:active {
  background: rgba(255, 255, 255, 0.14);
}
</style>
