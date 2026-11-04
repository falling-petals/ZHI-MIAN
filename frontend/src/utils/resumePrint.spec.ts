import { describe, expect, it } from 'vitest'
import { resolveResumePrintScale } from './resumePrint'

describe('resolveResumePrintScale', () => {
  it('keeps short resumes at full size and scales content that still fits legibly', () => {
    expect(resolveResumePrintScale(900, 1000)).toBe(1)
    expect(resolveResumePrintScale(1200, 1000)).toBeCloseTo(1000 / 1200)
  })

  it('rejects invalid measurements and content that would need less than 75 percent', () => {
    expect(resolveResumePrintScale(0, 1000)).toBeNull()
    expect(resolveResumePrintScale(1400, 1000)).toBeNull()
  })
})
