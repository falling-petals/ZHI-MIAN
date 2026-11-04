import { describe, expect, it, vi } from 'vitest'

vi.mock('./http', () => ({
  http: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
  unwrap: vi.fn(async (input) => input),
}))

import { http } from './http'
import { parseResumeFile, polishText } from './resume'

describe('resume api', () => {
  it('posts multipart file to parse endpoint', () => {
    const file = new File(['%PDF'], 'resume.pdf', { type: 'application/pdf' })
    parseResumeFile(file)
    const [url, data] = vi.mocked(http.post).mock.calls.at(-1)!
    expect(url).toBe('/resumes/parse')
    expect((data as FormData).get('file')).toBe(file)
  })

  it('posts polish request with field type and context', () => {
    polishText({
      fieldType: 'PROJECT_DESCRIPTION',
      text: '做了一个外卖系统',
      context: { targetRole: 'Java 后端', skills: ['Java'] },
    })
    const [url, body] = vi.mocked(http.post).mock.calls.at(-1)!
    expect(url).toBe('/resumes/polish')
    expect(body).toEqual({
      fieldType: 'PROJECT_DESCRIPTION',
      text: '做了一个外卖系统',
      context: { targetRole: 'Java 后端', skills: ['Java'] },
    })
  })
})
