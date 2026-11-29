<script setup lang="ts">
/**
 * 扫码面板（V2）：getUserMedia 取景 → 每 250ms 抓帧到 canvas → 交给注入的解码器（qr.ts 约定的 QrDecoder）。
 * 不加依赖：默认解码器是浏览器原生 BarcodeDetector（qr.ts 的 createDefaultDecoder），不支持时由父组件引导手输。
 * 识别成功或组件卸载时必须停止取景（停掉所有 track）。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import type { QrDecoder } from '../utils/qr'

export type CameraErrorKind = 'denied' | 'notfound' | 'other'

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

let stream: MediaStream | null = null
let timer: ReturnType<typeof setInterval> | null = null
let hintTimer: ReturnType<typeof setTimeout> | null = null
let busy = false

async function start(): Promise<void> {
  if (!props.decoder) {
    emit('unsupported')
    return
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
  timer = setInterval(capture, 250)
  hintTimer = setTimeout(() => emit('hint'), props.hintAfter)
}

async function capture(): Promise<void> {
  if (busy) return
  const v = video.value
  const c = canvas.value
  if (!v || !c || !props.decoder || v.readyState < 2) return
  const w = v.videoWidth
  const h = v.videoHeight
  if (!w || !h) return
  busy = true
  try {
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
  <div class="scan-mask">
    <div class="scan-box">
      <video ref="video" playsinline muted autoplay class="scan-video" />
      <canvas ref="canvas" class="scan-canvas" />
      <div class="scan-frame" />
      <p class="scan-tip">
        {{ status === 'starting' ? '正在启动摄像头…' : '将游客手机上的动态码放入框内，自动识别' }}
      </p>
      <div class="scan-actions">
        <button class="btn-ghost" @click="close">关闭</button>
        <button class="btn-ghost" @click="toManual">改用手输卡号</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.scan-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  background: rgba(0, 0, 0, 0.92);
  display: flex;
  align-items: center;
  justify-content: center;
}
.scan-box {
  width: 100%;
  max-width: 420px;
  padding: 16px;
  position: relative;
}
.scan-video {
  width: 100%;
  aspect-ratio: 3 / 4;
  object-fit: cover;
  background: #000;
  border-radius: 12px;
  display: block;
}
.scan-canvas {
  display: none;
}
.scan-frame {
  position: absolute;
  left: 50%;
  top: 16px;
  width: 70%;
  aspect-ratio: 1;
  transform: translateX(-50%);
  margin-top: 12%;
  border: 3px solid #fff;
  border-radius: 12px;
  box-shadow: 0 0 0 100vmax rgba(0, 0, 0, 0.25);
  pointer-events: none;
}
.scan-tip {
  color: #fff;
  text-align: center;
  font-size: 16px;
  margin: 14px 0;
}
.scan-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
</style>
