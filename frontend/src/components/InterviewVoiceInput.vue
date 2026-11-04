<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { LoaderCircle, Mic, Square } from 'lucide-vue-next'
import { errorMessage } from '../api/http'
import { transcribeInterviewAudio } from '../api/interview'
import {
  InterviewAudioError,
  MIN_RECORDING_MS,
  type InterviewAudioRecording,
  isInterviewAudioSupported,
  startInterviewAudioRecording,
} from '../audio/interviewAudio'

const props = defineProps<{ interviewId: string | number }>()
const emit = defineEmits<{ transcribed: [text: string]; busyChange: [busy: boolean] }>()

const state = ref<'idle' | 'requesting' | 'recording' | 'transcribing'>('idle')
const speechError = ref('')
const elapsedMs = ref(0)
let recording: InterviewAudioRecording | null = null
let timer: ReturnType<typeof setInterval> | null = null
let disposed = false

const isBusy = computed(() => state.value !== 'idle')
const elapsedLabel = computed(() => formatDuration(elapsedMs.value))

async function startRecording() {
  if (isBusy.value) return
  speechError.value = ''
  if (!isInterviewAudioSupported()) {
    speechError.value = '当前浏览器不支持语音输入，请使用 Chrome 或 Edge，或改用键盘。'
    return
  }
  setState('requesting')
  try {
    recording = await startInterviewAudioRecording(() => void stopAndTranscribe())
    if (disposed) {
      await recording.cancel()
      return
    }
    elapsedMs.value = 0
    setState('recording')
    timer = setInterval(() => {
      elapsedMs.value = recording?.durationMs() ?? elapsedMs.value
    }, 250)
  } catch (error) {
    speechError.value = captureErrorMessage(error)
    setState('idle')
  }
}

async function stopAndTranscribe() {
  if (state.value !== 'recording' || !recording) return
  clearTimer()
  const activeRecording = recording
  recording = null
  setState('transcribing')
  try {
    const result = await activeRecording.stop()
    elapsedMs.value = result.durationMs
    if (result.durationMs < MIN_RECORDING_MS || result.wav.size <= 44) {
      speechError.value = '录音时间过短，请至少录制半秒后再试。'
      return
    }
    const transcription = await transcribeInterviewAudio(props.interviewId, result.wav)
    if (!disposed) emit('transcribed', transcription.text)
  } catch (error) {
    if (!disposed) speechError.value = errorMessage(error)
  } finally {
    if (!disposed) setState('idle')
  }
}

function setState(next: typeof state.value) {
  state.value = next
  emit('busyChange', next !== 'idle')
}

function clearTimer() {
  if (timer) clearInterval(timer)
  timer = null
}

function captureErrorMessage(error: unknown) {
  if (error instanceof InterviewAudioError && error.code === 'UNSUPPORTED') {
    return '当前浏览器不支持语音输入，请使用 Chrome 或 Edge，或改用键盘。'
  }
  if (error instanceof DOMException && (error.name === 'NotAllowedError' || error.name === 'SecurityError')) {
    return '麦克风权限被拒绝，请在浏览器设置中开启后重试，或改用键盘。'
  }
  if (error instanceof DOMException && error.name === 'NotFoundError') {
    return '未检测到可用麦克风，请检查设备或改用键盘。'
  }
  return '无法开始录音，请检查麦克风后重试，或改用键盘。'
}

function formatDuration(milliseconds: number) {
  const totalSeconds = Math.min(180, Math.floor(milliseconds / 1000))
  return `${String(Math.floor(totalSeconds / 60)).padStart(2, '0')}:${String(totalSeconds % 60).padStart(2, '0')}`
}

onBeforeUnmount(() => {
  disposed = true
  clearTimer()
  void recording?.cancel()
  recording = null
})
</script>

<template>
  <div class="interview-voice-input">
    <button
      v-if="state === 'recording'"
      class="interview-voice-button is-recording"
      type="button"
      aria-label="停止录音"
      title="停止录音"
      @click="stopAndTranscribe"
    >
      <Square :size="15" aria-hidden="true" />
      <span>{{ elapsedLabel }}</span>
    </button>
    <button
      v-else
      class="interview-voice-button"
      type="button"
      :disabled="isBusy"
      aria-label="语音输入"
      title="语音输入"
      @click="startRecording"
    >
      <LoaderCircle v-if="state === 'requesting' || state === 'transcribing'" class="is-spinning" :size="17" aria-hidden="true" />
      <Mic v-else :size="18" aria-hidden="true" />
    </button>
    <span v-if="state === 'requesting'" class="interview-voice-status" role="status">正在请求麦克风…</span>
    <span v-else-if="state === 'transcribing'" class="interview-voice-status" role="status">正在转写…</span>
    <p v-if="speechError" class="interview-voice-error" role="alert">{{ speechError }}</p>
  </div>
</template>
