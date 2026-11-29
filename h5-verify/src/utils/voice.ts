/**
 * 语音播报（speechSynthesis，特性检测、先 cancel 再 speak、lang=zh-CN、不抛错）。
 * 浏览器自动播放限制：在「确认核销」的点击事件里先调一次 unlockVoice()，结果页再 speak() 才能出声。
 */

export function isVoiceSupported(): boolean {
  return typeof globalThis.speechSynthesis !== 'undefined' && typeof (globalThis as { SpeechSynthesisUtterance?: unknown }).SpeechSynthesisUtterance === 'function'
}

function safeSpeak(text: string): void {
  try {
    if (!isVoiceSupported()) return
    const Utterance = (globalThis as unknown as { SpeechSynthesisUtterance: new (t: string) => SpeechSynthesisUtterance }).SpeechSynthesisUtterance
    globalThis.speechSynthesis.cancel()
    if (!text) return
    const u = new Utterance(text)
    u.lang = 'zh-CN'
    u.rate = 1
    globalThis.speechSynthesis.speak(u)
  } catch {
    /* 语音失败不影响业务 */
  }
}

/** 在用户手势内调用，解锁后续自动播放 */
export function unlockVoice(): void {
  safeSpeak('')
}

/** 播报文案，如「核销成功」「核销失败」 */
export function speak(text: string): void {
  safeSpeak(text)
}
