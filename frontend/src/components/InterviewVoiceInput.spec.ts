import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  supported: vi.fn(),
  start: vi.fn(),
  transcribe: vi.fn(),
}))

vi.mock('../audio/interviewAudio', () => ({
  InterviewAudioError: class InterviewAudioError extends Error {
    constructor(public code: string) { super(code) }
  },
  MIN_RECORDING_MS: 500,
  isInterviewAudioSupported: mocks.supported,
  startInterviewAudioRecording: mocks.start,
}))

vi.mock('../api/interview', () => ({ transcribeInterviewAudio: mocks.transcribe }))
vi.mock('../api/http', () => ({ errorMessage: (error: unknown) => error instanceof Error ? error.message : '请求失败' }))

import InterviewVoiceInput from './InterviewVoiceInput.vue'

describe('InterviewVoiceInput', () => {
  beforeEach(() => {
    mocks.supported.mockReset().mockReturnValue(true)
    mocks.start.mockReset()
    mocks.transcribe.mockReset()
  })

  it('records, shows transcription progress, and emits text without submitting it', async () => {
    const stop = vi.fn().mockResolvedValue({
      wav: new Blob([new Uint8Array(100)], { type: 'audio/wav' }),
      durationMs: 1_200,
    })
    mocks.start.mockResolvedValue({ durationMs: () => 1_200, stop, cancel: vi.fn() })
    let resolveTranscription!: (value: { text: string }) => void
    mocks.transcribe.mockReturnValue(new Promise(resolve => { resolveTranscription = resolve }))
    const wrapper = mount(InterviewVoiceInput, { props: { interviewId: '10' } })

    await wrapper.get('[aria-label="语音输入"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('.interview-voice-button').classes()).toContain('is-recording')

    await wrapper.get('[aria-label="停止录音"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('正在转写')

    resolveTranscription({ text: '转写后的回答' })
    await flushPromises()
    expect(mocks.transcribe).toHaveBeenCalledWith('10', expect.any(Blob))
    expect(wrapper.emitted('transcribed')).toEqual([['转写后的回答']])
    expect(wrapper.emitted('busyChange')?.at(-1)).toEqual([false])
  })

  it('keeps keyboard fallback available when permission is denied', async () => {
    mocks.start.mockRejectedValue(new DOMException('denied', 'NotAllowedError'))
    const wrapper = mount(InterviewVoiceInput, { props: { interviewId: '10' } })

    await wrapper.get('[aria-label="语音输入"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('麦克风权限被拒绝')
    expect(wrapper.get('[aria-label="语音输入"]').attributes('disabled')).toBeUndefined()
  })

  it('rejects recordings shorter than half a second before uploading', async () => {
    mocks.start.mockResolvedValue({
      durationMs: () => 100,
      stop: vi.fn().mockResolvedValue({ wav: new Blob([new Uint8Array(50)]), durationMs: 100 }),
      cancel: vi.fn(),
    })
    const wrapper = mount(InterviewVoiceInput, { props: { interviewId: '10' } })

    await wrapper.get('[aria-label="语音输入"]').trigger('click')
    await flushPromises()
    await wrapper.get('[aria-label="停止录音"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('录音时间过短')
    expect(mocks.transcribe).not.toHaveBeenCalled()
  })
})
