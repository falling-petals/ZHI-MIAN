class ZhimianPcmCaptureProcessor extends AudioWorkletProcessor {
  constructor() {
    super()
    this.frames = 0
    this.maxFrames = Number.POSITIVE_INFINITY
    this.reachedLimit = false
    this.port.onmessage = (event) => {
      if (event.data?.type === 'configure' && Number.isFinite(event.data.maxFrames)) {
        this.maxFrames = Math.max(1, event.data.maxFrames)
      }
    }
  }

  process(inputs) {
    const channel = inputs[0]?.[0]
    if (!channel || this.reachedLimit) return true
    const remaining = this.maxFrames - this.frames
    const length = Math.min(channel.length, remaining)
    if (length > 0) {
      const chunk = channel.slice(0, length)
      this.frames += chunk.length
      this.port.postMessage({ type: 'pcm', chunk }, [chunk.buffer])
    }
    if (this.frames >= this.maxFrames) {
      this.reachedLimit = true
      this.port.postMessage({ type: 'max-duration' })
    }
    return true
  }
}

registerProcessor('zhimian-pcm-capture', ZhimianPcmCaptureProcessor)
