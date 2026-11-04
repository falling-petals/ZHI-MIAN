import { beforeEach, describe, expect, it, vi } from 'vitest'

const { get, post } = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))

vi.mock('./http', () => ({
  http: { get, post },
  unwrap: (request: unknown) => request,
}))

import { createInterview, finishInterview, listInterviews, submitInterviewAnswer, transcribeInterviewAudio } from './interview'

describe('createInterview', () => {
  beforeEach(() => {
    get.mockReset()
    post.mockReset()
  })

  it('发送会话、可选简历和可选岗位调研', () => {
    createInterview({ conversationId: 21, resumeId: 7, jobResearchTaskId: 9 })

    expect(post).toHaveBeenCalledWith(
      '/interviews',
      { conversationId: 21, resumeId: 7, jobResearchTaskId: 9 },
      { timeout: 120_000 },
    )
  })

  it('请求并返回面试档案摘要列表', () => {
    const summaries = [{
      id: 8,
      targetRole: 'Java 后端实习岗',
      status: 'IN_PROGRESS',
      answeredCount: 2,
      createdAt: '2026-07-24T10:00:00',
      completedAt: null,
    }]
    get.mockReturnValue(summaries)

    expect(listInterviews()).toEqual(summaries)
    expect(get).toHaveBeenCalledWith('/interviews')
  })
})

describe('面试同步 AI 请求', () => {
  beforeEach(() => post.mockReset())

  it('为回答评价和报告生成保留两分钟处理时间', () => {
    submitInterviewAnswer(8, '我通过缓存优化了热点数据访问性能。')
    finishInterview(8)

    expect(post).toHaveBeenNthCalledWith(
      1,
      '/interviews/8/answers',
      { answer: '我通过缓存优化了热点数据访问性能。' },
      { timeout: 120_000 },
    )
    expect(post).toHaveBeenNthCalledWith(2, '/interviews/8/finish', undefined, { timeout: 120_000 })
  })

  it('以 WAV multipart 上传录音并为转写保留四分钟', () => {
    transcribeInterviewAudio(8, new Blob(['wav'], { type: 'audio/wav' }))

    const [url, body, config] = post.mock.calls[0]
    const file = (body as FormData).get('file') as File
    expect(url).toBe('/interviews/8/transcriptions')
    expect(file.name).toBe('interview-answer.wav')
    expect(file.type).toBe('audio/wav')
    expect(config).toEqual({ timeout: 240_000 })
  })
})
