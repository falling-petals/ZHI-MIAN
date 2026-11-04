import { beforeEach, describe, expect, it, vi } from 'vitest'

const { post } = vi.hoisted(() => ({ post: vi.fn() }))

vi.mock('./http', () => ({
  http: { post },
  unwrap: (request: unknown) => request,
}))

import { createResumeAnalysis, saveResumeOptimization } from './analysis'

describe('createResumeAnalysis', () => {
  beforeEach(() => post.mockReset())

  it('简历优化不混入调研任务并保留两分钟处理时间', () => {
    createResumeAnalysis(1, 2)

    expect(post).toHaveBeenCalledWith(
      '/resume-analyses',
      { resumeId: 1 },
      { timeout: 120_000 },
    )
  })

  it('保存时只发送模式和后端生成的改动 ID', () => {
    saveResumeOptimization(31, { mode: 'OVERWRITE', selectedChangeIds: ['change-1'] })

    expect(post).toHaveBeenCalledWith('/resume-analyses/31/save', {
      mode: 'OVERWRITE', selectedChangeIds: ['change-1'],
    })
  })

})
