import { afterEach, describe, expect, it, vi } from 'vitest'
import { isVoiceSupported, speak, unlockVoice } from '../voice'

describe('voice', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('没有 speechSynthesis 时静默，不抛错', () => {
    vi.stubGlobal('speechSynthesis', undefined)
    vi.stubGlobal('SpeechSynthesisUtterance', undefined)
    expect(isVoiceSupported()).toBe(false)
    expect(() => speak('核销成功')).not.toThrow()
    expect(() => unlockVoice()).not.toThrow()
  })

  it('有 speechSynthesis 时先 cancel 再 speak，lang=zh-CN', () => {
    const speakFn = vi.fn()
    vi.stubGlobal('speechSynthesis', { cancel: vi.fn(), speak: speakFn })
    class Utterance {
      lang = ''
      rate = 1
      constructor(public text: string) {}
    }
    vi.stubGlobal('SpeechSynthesisUtterance', Utterance)
    expect(isVoiceSupported()).toBe(true)
    speak('核销成功')
    expect(globalThis.speechSynthesis.cancel).toHaveBeenCalled()
    expect(speakFn).toHaveBeenCalledTimes(1)
    const u = speakFn.mock.calls[0][0] as InstanceType<typeof Utterance>
    expect(u.text).toBe('核销成功')
    expect(u.lang).toBe('zh-CN')
  })

  it('unlockVoice 只 cancel，不发声', () => {
    const speakFn = vi.fn()
    vi.stubGlobal('speechSynthesis', { cancel: vi.fn(), speak: speakFn })
    class Utterance {
      lang = ''
      rate = 1
      constructor(public text: string) {}
    }
    vi.stubGlobal('SpeechSynthesisUtterance', Utterance)
    unlockVoice()
    expect(speakFn).not.toHaveBeenCalled()
  })
})
