export const INTERVIEW_AUDIO_SAMPLE_RATE = 16_000
export const MAX_RECORDING_SECONDS = 180
export const MIN_RECORDING_MS = 500

type AudioContextConstructor = new (options?: AudioContextOptions) => AudioContext
type AudioWindow = Window & typeof globalThis & { webkitAudioContext?: AudioContextConstructor }

export class InterviewAudioError extends Error {
  constructor(public readonly code: 'UNSUPPORTED') {
    super(code)
  }
}

export interface InterviewAudioRecording {
  durationMs(): number
  stop(): Promise<{ wav: Blob; durationMs: number }>
  cancel(): Promise<void>
}

export function isInterviewAudioSupported() {
  if (typeof window === 'undefined' || typeof navigator === 'undefined') return false
  const browser = window as AudioWindow
  const runtimeWindow = browser as unknown as Record<string, unknown>
  const runtimeMedia = navigator.mediaDevices as unknown as Record<string, unknown> | undefined
  return Boolean(runtimeMedia
    && typeof runtimeMedia.getUserMedia === 'function'
    && (typeof runtimeWindow.AudioContext === 'function' || typeof runtimeWindow.webkitAudioContext === 'function')
    && typeof runtimeWindow.AudioWorkletNode === 'function')
}

export function mergePcmChunks(chunks: Float32Array[]) {
  const merged = new Float32Array(chunks.reduce((sum, chunk) => sum + chunk.length, 0))
  let offset = 0
  for (const chunk of chunks) {
    merged.set(chunk, offset)
    offset += chunk.length
  }
  return merged
}

export function resampleMonoPcm(input: Float32Array, sourceRate: number, targetRate = INTERVIEW_AUDIO_SAMPLE_RATE) {
  if (sourceRate <= 0 || targetRate <= 0) throw new Error('Invalid sample rate')
  if (sourceRate === targetRate) return input.slice()
  const ratio = sourceRate / targetRate
  const output = new Float32Array(Math.max(1, Math.round(input.length / ratio)))
  for (let index = 0; index < output.length; index += 1) {
    const start = Math.floor(index * ratio)
    const end = Math.min(input.length, Math.max(start + 1, Math.floor((index + 1) * ratio)))
    let total = 0
    for (let source = start; source < end; source += 1) total += input[source]
    output[index] = total / (end - start)
  }
  return output
}

export function encodeMonoPcm16WavBuffer(chunks: Float32Array[], sourceRate: number, targetRate = INTERVIEW_AUDIO_SAMPLE_RATE) {
  const samples = resampleMonoPcm(mergePcmChunks(chunks), sourceRate, targetRate)
  const buffer = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(buffer)
  writeAscii(view, 0, 'RIFF')
  view.setUint32(4, 36 + samples.length * 2, true)
  writeAscii(view, 8, 'WAVE')
  writeAscii(view, 12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true)
  view.setUint16(22, 1, true)
  view.setUint32(24, targetRate, true)
  view.setUint32(28, targetRate * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  writeAscii(view, 36, 'data')
  view.setUint32(40, samples.length * 2, true)
  samples.forEach((sample, index) => {
    const clamped = Math.max(-1, Math.min(1, sample))
    view.setInt16(44 + index * 2, clamped < 0 ? clamped * 0x8000 : clamped * 0x7fff, true)
  })
  return buffer
}

export function encodeMonoPcm16Wav(chunks: Float32Array[], sourceRate: number) {
  return new Blob([encodeMonoPcm16WavBuffer(chunks, sourceRate)], { type: 'audio/wav' })
}

export async function startInterviewAudioRecording(onMaxDuration?: () => void): Promise<InterviewAudioRecording> {
  if (!isInterviewAudioSupported()) throw new InterviewAudioError('UNSUPPORTED')
  const browser = window as AudioWindow
  const AudioContextClass = browser.AudioContext || browser.webkitAudioContext!
  let stream: MediaStream | null = null
  let context: AudioContext | null = null
  try {
    stream = await navigator.mediaDevices.getUserMedia({
      audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    })
    context = new AudioContextClass()
    await context.audioWorklet.addModule('/audio-recorder-worklet.js')
    const source = context.createMediaStreamSource(stream)
    const worklet = new AudioWorkletNode(context, 'zhimian-pcm-capture')
    const silentOutput = context.createGain()
    silentOutput.gain.value = 0
    source.connect(worklet)
    worklet.connect(silentOutput)
    silentOutput.connect(context.destination)
    if (context.state === 'suspended') await context.resume()

    const chunks: Float32Array[] = []
    let frames = 0
    let stopped = false
    worklet.port.onmessage = (event) => {
      if (event.data?.type === 'pcm' && event.data.chunk instanceof Float32Array) {
        chunks.push(event.data.chunk)
        frames += event.data.chunk.length
      } else if (event.data?.type === 'max-duration') {
        onMaxDuration?.()
      }
    }
    worklet.port.postMessage({ type: 'configure', maxFrames: Math.round(context.sampleRate * MAX_RECORDING_SECONDS) })

    const cleanup = async () => {
      if (stopped) return
      stopped = true
      worklet.port.onmessage = null
      source.disconnect()
      worklet.disconnect()
      silentOutput.disconnect()
      stream?.getTracks().forEach(track => track.stop())
      if (context && context.state !== 'closed') await context.close()
    }

    return {
      durationMs: () => frames / context!.sampleRate * 1000,
      stop: async () => {
        const durationMs = frames / context!.sampleRate * 1000
        const sourceRate = context!.sampleRate
        await cleanup()
        return { wav: encodeMonoPcm16Wav(chunks, sourceRate), durationMs }
      },
      cancel: async () => {
        await cleanup()
        chunks.length = 0
      },
    }
  } catch (error) {
    stream?.getTracks().forEach(track => track.stop())
    if (context && context.state !== 'closed') await context.close()
    throw error
  }
}

function writeAscii(view: DataView, offset: number, value: string) {
  for (let index = 0; index < value.length; index += 1) view.setUint8(offset + index, value.charCodeAt(index))
}
