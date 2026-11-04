import { describe, expect, it } from 'vitest'
import { encodeMonoPcm16WavBuffer, resampleMonoPcm } from './interviewAudio'

describe('interviewAudio', () => {
  it('resamples 48kHz mono PCM to 16kHz', () => {
    const source = new Float32Array(48_000).fill(0.25)
    const result = resampleMonoPcm(source, 48_000)

    expect(result).toHaveLength(16_000)
    expect(result[0]).toBeCloseTo(0.25)
  })

  it('encodes a mono 16-bit 16kHz RIFF/WAVE file and clamps samples', () => {
    const buffer = encodeMonoPcm16WavBuffer([new Float32Array([-2, 0, 2])], 16_000)
    const view = new DataView(buffer)
    const ascii = (offset: number, length: number) => String.fromCharCode(
      ...new Uint8Array(buffer, offset, length),
    )

    expect(ascii(0, 4)).toBe('RIFF')
    expect(ascii(8, 4)).toBe('WAVE')
    expect(ascii(36, 4)).toBe('data')
    expect(view.getUint16(22, true)).toBe(1)
    expect(view.getUint32(24, true)).toBe(16_000)
    expect(view.getUint16(34, true)).toBe(16)
    expect(view.getInt16(44, true)).toBe(-32768)
    expect(view.getInt16(46, true)).toBe(0)
    expect(view.getInt16(48, true)).toBe(32767)
  })
})
