import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import JobResearchDetailView from './JobResearchDetailView.vue'
import { getJobResearch, getJobResearchResult } from '../api/jobResearch'

const navigation = vi.hoisted(() => ({ query: {} as Record<string, string>, push: vi.fn() }))
const conversation = vi.hoisted(() => ({ activateRoute: vi.fn(), send: vi.fn() }))

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: navigation.query }),
  useRouter: () => ({ push: navigation.push }),
}))

vi.mock('../stores/conversation', () => ({ useConversationStore: () => conversation }))

vi.mock('../api/jobResearch', () => ({
  getJobResearch: vi.fn(),
  getJobResearchLogs: vi.fn().mockResolvedValue([]),
  getJobResearchResult: vi.fn().mockResolvedValue({
    postings: [],
    summary: {
      requiredSkills: [],
      preferredSkills: [],
      marketKeywords: [],
      summary: '岗位需求稳定。',
    },
  }),
}))

describe('JobResearchDetailView', () => {
  afterEach(() => {
    vi.useRealTimers()
    vi.clearAllMocks()
    navigation.query = {}
  })

  it('任务未结束时每两秒刷新并在成功时停止', async () => {
    vi.useFakeTimers()
    vi.mocked(getJobResearch)
      .mockResolvedValueOnce({ id: 1, role: 'Java 开发工程师', city: '青岛', keywords: '', status: 'RUNNING', sampleCount: 0 })
      .mockResolvedValueOnce({ id: 1, role: 'Java 开发工程师', city: '青岛', keywords: '', status: 'SUCCEEDED', sampleCount: 5 })

    const wrapper = mount(JobResearchDetailView, {
      props: { id: '1' },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })
    await vi.advanceTimersByTimeAsync(0)
    await vi.advanceTimersByTimeAsync(2000)

    expect(getJobResearch).toHaveBeenCalledTimes(2)
    expect(getJobResearchResult).toHaveBeenCalledWith('1')
    expect(wrapper.text()).toContain('岗位洞察已生成')
    await vi.advanceTimersByTimeAsync(4000)
    expect(getJobResearch).toHaveBeenCalledTimes(2)
  })

  it('优先展示岗位摘要和五个代表来源并折叠 Agent 过程', async () => {
    vi.mocked(getJobResearch).mockResolvedValue({
      id: 1,
      role: 'Java 开发工程师',
      city: '青岛',
      keywords: 'Spring Boot',
      status: 'SUCCEEDED',
      sampleCount: 7,
    })
    vi.mocked(getJobResearchResult).mockResolvedValue({
      summary: {
        summary: '企业更看重工程实践和问题拆解能力。',
        requiredSkills: ['Java', 'Spring Boot'],
        preferredSkills: ['Redis'],
        marketKeywords: ['微服务'],
      },
      postings: Array.from({ length: 7 }, (_, index) => ({
        id: index + 1,
        title: `岗位样本 ${index + 1}`,
        company: `公司 ${index + 1}`,
        sourceName: '公开招聘页',
        sourceUrl: `https://example.com/jobs/${index + 1}`,
      })),
    })

    const wrapper = mount(JobResearchDetailView, {
      props: { id: '1' },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })
    await vi.waitFor(() => expect(getJobResearchResult).toHaveBeenCalledWith('1'))

    expect(wrapper.text()).toContain('企业更看重工程实践和问题拆解能力。')
    expect(wrapper.text()).toContain('岗位样本 5')
    expect(wrapper.text()).not.toContain('岗位样本 6')
    expect(wrapper.get('button[data-testid="toggle-sources"]').text()).toContain('查看全部 7 个来源')
    expect(wrapper.get('details[data-testid="agent-process"]').attributes('open')).toBeUndefined()
  })

  it('提供岗位匹配诊断并在原会话中继续追问', async () => {
    navigation.query = { conversationId: '91' }
    vi.mocked(getJobResearch).mockResolvedValue({
      id: 1, role: 'Java 开发工程师', city: '青岛', keywords: '', status: 'SUCCEEDED', sampleCount: 5,
    })
    conversation.activateRoute.mockResolvedValue(undefined)
    conversation.send.mockResolvedValue({ runId: 'run-2', jobResearchTaskId: null, messageId: 42 })
    const wrapper = mount(JobResearchDetailView, {
      props: { id: '1' },
      global: { stubs: { RouterLink: { props: ['to'], template: '<a :data-to="JSON.stringify(to)"><slot /></a>' } } },
    })
    await vi.waitFor(() => expect(getJobResearchResult).toHaveBeenCalledWith('1'))

    expect(wrapper.text()).toContain('岗位匹配诊断')
    expect(wrapper.text()).not.toContain('基于调研优化简历')
    const diagnosisLink = wrapper.findAll('a').find((link) => link.text().includes('岗位匹配诊断'))
    expect(JSON.parse(diagnosisLink!.attributes('data-to')!)).toEqual({
      path: '/conversations/91',
      query: { workflow: 'JOB_MATCH_DIAGNOSIS', jobResearchTaskId: '1' },
    })
    await wrapper.get('[data-test="research-follow-up"]').setValue('按优先级给我一份学习路线')
    await wrapper.get('[data-test="research-follow-up-form"]').trigger('submit')

    expect(conversation.activateRoute).toHaveBeenCalledWith(91)
    expect(conversation.send).toHaveBeenCalledWith({ message: '按优先级给我一份学习路线' })
    expect(navigation.push).toHaveBeenCalledWith('/conversations/91')
  })
})
