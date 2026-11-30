import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import Vant from 'vant'
import ScanPanel from '../ScanPanel.vue'
import type { QrDecoder } from '../../utils/qr'

function fakeStream() {
  const stop = vi.fn()
  return { stream: { getTracks: () => [{ stop }] } as unknown as MediaStream, stop }
}

describe('ScanPanel', () => {
  let getUserMedia: ReturnType<typeof vi.fn>

  beforeEach(() => {
    getUserMedia = vi.fn()
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia }, configurable: true })
    // jsdom 的 video 没有 play / videoWidth，canvas 没有 2d 上下文：打最小桩
    HTMLMediaElement.prototype.play = vi.fn().mockResolvedValue(undefined)
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
      drawImage: () => {},
      getImageData: () => ({ data: new Uint8ClampedArray(4), width: 1, height: 1 }) as ImageData,
    } as unknown as CanvasRenderingContext2D)
  })
  afterEach(() => {
    vi.useRealTimers()
    document.body.innerHTML = ''
  })

  it('解码器为空 → unsupported，不申请摄像头', () => {
    const wrapper = mount(ScanPanel, { props: { decoder: null }, global: { plugins: [Vant] } })
    expect(wrapper.emitted('unsupported')).toHaveLength(1)
    expect(getUserMedia).not.toHaveBeenCalled()
  })

  it('jsQR 库加载失败（弱网）→ unsupported，并停掉取景', async () => {
    const { stream, stop } = fakeStream()
    getUserMedia.mockResolvedValue(stream)
    const decoder: QrDecoder = Object.assign(vi.fn(() => null), { kind: 'jsqr' as const, ready: Promise.resolve(false) })
    const wrapper = mount(ScanPanel, { props: { decoder }, global: { plugins: [Vant] } })
    await flushPromises()
    expect(wrapper.emitted('unsupported')).toHaveLength(1)
    expect(stop).toHaveBeenCalled()
  })

  it('jsQR 库加载成功时不报 unsupported', async () => {
    const { stream } = fakeStream()
    getUserMedia.mockResolvedValue(stream)
    const decoder: QrDecoder = Object.assign(vi.fn(() => null), { kind: 'jsqr' as const, ready: Promise.resolve(true) })
    const wrapper = mount(ScanPanel, { props: { decoder }, global: { plugins: [Vant] } })
    await flushPromises()
    expect(wrapper.emitted('unsupported')).toBeUndefined()
  })

  it('拿到取景后定时抓帧；识别成功 → decoded，并停掉所有 track', async () => {
    vi.useFakeTimers()
    const { stream, stop } = fakeStream()
    getUserMedia.mockResolvedValue(stream)
    const decoder: QrDecoder = vi.fn(() => 'YQ2600001234|ABC')
    const wrapper = mount(ScanPanel, { props: { decoder }, global: { plugins: [Vant] } })
    await flushPromises()
    expect(getUserMedia).toHaveBeenCalledWith({ video: { facingMode: 'environment', width: { ideal: 1280 }, height: { ideal: 720 } }, audio: false })
    const video = wrapper.find('video').element as HTMLVideoElement
    Object.defineProperty(video, 'videoWidth', { value: 320, configurable: true })
    Object.defineProperty(video, 'videoHeight', { value: 240, configurable: true })
    Object.defineProperty(video, 'readyState', { value: 4, configurable: true })
    vi.advanceTimersByTime(250)
    await flushPromises()
    expect(decoder).toHaveBeenCalled()
    expect(wrapper.emitted('decoded')?.[0]).toEqual(['YQ2600001234|ABC'])
    expect(stop).toHaveBeenCalled()
  })

  it('组件卸载时停止取景', async () => {
    const { stream, stop } = fakeStream()
    getUserMedia.mockResolvedValue(stream)
    const wrapper = mount(ScanPanel, { props: { decoder: () => null }, global: { plugins: [Vant] } })
    await flushPromises()
    wrapper.unmount()
    expect(stop).toHaveBeenCalled()
  })

  it('jsQR 兜底解码器：每 150ms 取一帧，帧缩到 480px 宽以内', async () => {
    vi.useFakeTimers()
    const { stream } = fakeStream()
    getUserMedia.mockResolvedValue(stream)
    const decoder: QrDecoder = Object.assign(vi.fn(() => null), { kind: 'jsqr' as const })
    const wrapper = mount(ScanPanel, { props: { decoder }, global: { plugins: [Vant] } })
    await flushPromises()
    const video = wrapper.find('video').element as HTMLVideoElement
    Object.defineProperty(video, 'videoWidth', { value: 1280, configurable: true })
    Object.defineProperty(video, 'videoHeight', { value: 720, configurable: true })
    Object.defineProperty(video, 'readyState', { value: 4, configurable: true })
    vi.advanceTimersByTime(149)
    await flushPromises()
    expect(decoder).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    await flushPromises()
    expect(decoder).toHaveBeenCalledTimes(1)
    const canvas = wrapper.find('canvas').element as HTMLCanvasElement
    expect(canvas.width).toBe(480)
    expect(canvas.height).toBe(270)
    wrapper.unmount()
  })

  it('权限被拒 → camera-error(denied)', async () => {
    const err = new Error('denied')
    err.name = 'NotAllowedError'
    getUserMedia.mockRejectedValue(err)
    const wrapper = mount(ScanPanel, { props: { decoder: () => null }, global: { plugins: [Vant] } })
    await flushPromises()
    expect(wrapper.emitted('camera-error')?.[0]).toEqual(['denied'])
  })
})
