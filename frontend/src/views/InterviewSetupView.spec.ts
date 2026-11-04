import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  createInterview: vi.fn(),
  push: vi.fn(),
  listResumes: vi.fn(),
  listResearches: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: { conversationId: '21', jobResearchTaskId: '9' } }),
  useRouter: () => ({ push: mocks.push }),
  RouterLink: { template: '<a><slot /></a>' },
}))
vi.mock('../api/interview', () => ({ createInterview: mocks.createInterview }))
vi.mock('../api/resume', () => ({ listResumes: mocks.listResumes }))
vi.mock('../api/jobResearch', () => ({ listCompletedJobResearches: mocks.listResearches }))

import InterviewSetupView from './InterviewSetupView.vue'

describe('InterviewSetupView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.listResearches.mockResolvedValue([{ id: 9, role: 'Java 后端', city: '青岛', status: 'SUCCEEDED' }])
    mocks.createInterview.mockResolvedValue({ id: 55 })
  })

  it('submits the conversation source without requiring a saved resume', async () => {
    const wrapper = mount(InterviewSetupView, { global: { stubs: { RouterLink: true } } })
    await flushPromises()

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(mocks.listResumes).not.toHaveBeenCalled()
    expect(mocks.createInterview).toHaveBeenCalledWith({ conversationId: 21, jobResearchTaskId: 9 })
    expect(mocks.push).toHaveBeenCalledWith('/interviews/55')
  })
})
