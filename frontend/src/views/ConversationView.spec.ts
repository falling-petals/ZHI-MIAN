import { mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import ConversationView from './ConversationView.vue'
import ConversationSidebar from '../components/ConversationSidebar.vue'

const mocks = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn(), create: vi.fn(), load: vi.fn(), activateRoute: vi.fn(), cancelLoad: vi.fn(), resetConversation: vi.fn(), send: vi.fn(), editLatest: vi.fn(), retry: vi.fn(), reconnect: vi.fn(), stop: vi.fn(), listResumes: vi.fn(), markResumeSaved: vi.fn(), saveResumeOptimization: vi.fn() }))
const route = vi.hoisted(() => ({ params: {} as Record<string, string>, query: {} as Record<string, string> }))
const state = vi.hoisted(() => ({ session: null as any, messages: [] as any[], activities: [] as any[], resultCards: [] as any[], activeRunId: null as string | null, connectionState: 'idle' as string, isLoading: false, isSubmitting: false, error: null as string | null, retryState: null as any, reconnectState: null as any, retryDraft: null as any }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mocks.push, replace: mocks.replace }),
  useRoute: () => route,
}))

vi.mock('../api/resume', () => ({
  listResumes: mocks.listResumes,
  uploadResume: vi.fn(),
  parseJobDescription: vi.fn(),
}))
vi.mock('../api/analysis', () => ({ saveResumeOptimization: mocks.saveResumeOptimization }))

vi.mock('../stores/conversation', () => ({
  useConversationStore: () => ({
    get session() { return state.session },
    get messages() { return state.messages },
    get activities() { return state.activities },
    get resultCards() { return state.resultCards },
    get activeRunId() { return state.activeRunId },
    get connectionState() { return state.connectionState },
    get isLoading() { return state.isLoading },
    get isSubmitting() { return state.isSubmitting },
    get error() { return state.error },
    get retryState() { return state.retryState },
    get reconnectState() { return state.reconnectState },
    get retryDraft() { return state.retryDraft },
    create: mocks.create, load: mocks.load, activateRoute: mocks.activateRoute, cancelLoad: mocks.cancelLoad, resetConversation: mocks.resetConversation, send: mocks.send, editLatest: mocks.editLatest, retry: mocks.retry, reconnect: mocks.reconnect, stop: mocks.stop, markResumeSaved: mocks.markResumeSaved,
  }),
}))

function mountView() {
  return mount(ConversationView, {
    global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
  })
}

describe('ConversationView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.resetConversation.mockImplementation(() => undefined)
    mocks.activateRoute.mockImplementation(async () => undefined)
    state.session = null
    state.messages = []
    state.activities = []
    state.resultCards = []
    state.activeRunId = null
    state.connectionState = 'idle'
    state.isLoading = false
    state.isSubmitting = false
    state.error = null
    state.retryState = null
    state.reconnectState = null
    state.retryDraft = null
    route.params = {}
    route.query = {}
    mocks.create.mockResolvedValue({ sessionId: 91, resumeId: null })
    mocks.listResumes.mockResolvedValue([{
      id: 12, title: 'Java 后端简历', versionNo: 2, rawText: '完整简历正文', targetRole: 'Java 后端工程师', targetCity: '青岛',
    }])
  })

  it('shows the focused first-run prompt and three core capabilities', () => {
    const wrapper = mountView()
    expect(wrapper.get('h1').text()).toBe('告诉智面你想面试的岗位')
    expect(wrapper.findAll('[data-test="capability"]')).toHaveLength(3)
  })

  it('creates a conversation for the first message without a resume', async () => {
    const wrapper = mountView()
    await wrapper.get('textarea').setValue('我要准备产品经理面试')
    await wrapper.get('form').trigger('submit')
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ message: '我要准备产品经理面试', resumeId: null }))
    expect(mocks.send).not.toHaveBeenCalled()
  })

  it('does not navigate when create resolves after the view unmounts', async () => {
    const pending = new Promise<any>((resolve) => setTimeout(() => resolve({ sessionId: 92, resumeId: null }), 0))
    mocks.create.mockReturnValue(pending)
    const wrapper = mountView()
    await wrapper.get('textarea').setValue('离开前提交')
    const submit = wrapper.get('form').trigger('submit')
    wrapper.unmount()
    expect(mocks.cancelLoad).toHaveBeenCalledOnce()
    await submit
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(mocks.push).not.toHaveBeenCalled()
  })

  it('renders a started tool activity without exposing its parameters', () => {
    state.activities = [{ runId: 'run-1', tool: 'market_search', title: '岗位检索', summary: '正在整理岗位要求', status: 'running' }]
    state.activeRunId = 'run-1'
    state.connectionState = 'streaming'
    const wrapper = mountView()
    expect(wrapper.text()).toContain('岗位检索')
    expect(wrapper.text()).toContain('进行中')
    expect(wrapper.text()).not.toContain('market_search')
  })

  it('opens a purpose-specific resume picker before starting an interview capability', async () => {
    const wrapper = mountView()

    await wrapper.findAll('[data-test="capability"]')[0].trigger('click')
    await flushPromises()

    expect(document.body.querySelector('[role="dialog"]')?.textContent).toContain('选择用于模拟面试的简历')
    expect(mocks.create).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('removes agent progress once assistant output starts', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.activeRunId = 'run-1'
    state.connectionState = 'streaming'
    state.messages = [
      { id: 41, runId: 'run-1', role: 'USER', content: '我要准备面试', clientMessageKey: 'key-1' },
      { id: null, runId: 'run-1', role: 'ASSISTANT', content: '先从项目经历开始。', clientMessageKey: null },
    ]
    state.activities = [{ runId: 'run-1', tool: null, title: '正在理解你的需求', summary: '正在判断下一步', status: 'running' }]

    const wrapper = mountView()

    expect(wrapper.find('.agent-progress').exists()).toBe(false)
  })

  it('keeps a friendly research status visible after the assistant preface', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.activeRunId = 'run-research'
    state.connectionState = 'streaming'
    state.messages = [
      { id: 41, runId: 'run-research', role: 'USER', content: '调研青岛 Java 后端岗位', clientMessageKey: 'key-1' },
      { id: null, runId: 'run-research', role: 'ASSISTANT', content: '我现在开始调研，请稍等。', clientMessageKey: null },
    ]
    state.activities = [{ runId: 'run-research', tool: 'job-research', title: 'Research step complete', summary: 'Finished a job research step.', status: 'succeeded' }]

    const wrapper = mountView()

    expect(wrapper.get('[data-test="research-progress"]').text()).toContain('调研中……')
    expect(wrapper.get('[data-test="research-progress"]').text()).toContain('结果会自动显示在当前对话中')
  })

  it('renders only the newest profile readiness snapshot', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 40, runId: 'run-1', role: 'USER', content: '开始面试', clientMessageKey: 'key-1' },
      { id: 41, runId: 'run-2', role: 'USER', content: '我补充了教育背景', clientMessageKey: 'key-2' },
    ]
    state.resultCards = [
      {
        runId: 'run-1', sequence: 4, stage: 'profile-readiness', title: null, summary: null,
        payload: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景', '工作年限'], offerSaveResume: false, offerStartInterview: false },
        profileReadiness: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景', '工作年限'], offerSaveResume: false, offerStartInterview: false },
      },
      {
        runId: 'run-2', sequence: 4, stage: 'profile-readiness', title: null, summary: null,
        payload: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景'], offerSaveResume: false, offerStartInterview: false },
        profileReadiness: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景'], offerSaveResume: false, offerStartInterview: false },
      },
    ]

    const wrapper = mountView()

    expect(wrapper.findAll('.profile-action-card')).toHaveLength(1)
    expect(wrapper.text()).not.toContain('工作年限')
  })

  it('shows overwrite and new-version actions for verified unsaved facts', () => {
    state.session = { sessionId: 91, resumeId: 9 }
    state.messages = [{ id: 41, runId: 'run-save', role: 'USER', content: '补充项目', clientMessageKey: 'key' }]
    const readiness = {
      collectingProfile: false,
      missingProfileFields: [],
      offerSaveResume: true,
      offerStartInterview: false,
      existingResumeId: 9,
    }
    state.resultCards = [{
      runId: 'run-save', sequence: 4, stage: 'profile-readiness', title: '求职资料',
      summary: '资料已整理完成，可以保存到我的简历。', payload: readiness,
      profileReadiness: readiness,
    }]

    const wrapper = mountView()

    expect(wrapper.text()).toContain('覆盖当前简历')
    expect(wrapper.text()).toContain('另存为新版本')
    expect(wrapper.text()).not.toContain('面试资料已就绪')
  })

  it('hides stale profile readiness while the latest user turn is running', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 40, runId: 'run-1', role: 'USER', content: '开始面试', clientMessageKey: 'key-1' },
      { id: 41, runId: 'run-2', role: 'USER', content: '我的项目是校园预约系统', clientMessageKey: 'key-2' },
    ]
    state.resultCards = [{
      runId: 'run-1', sequence: 4, stage: 'profile-readiness', title: null, summary: null,
      payload: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景'], offerSaveResume: false, offerStartInterview: false },
      profileReadiness: { collectingProfile: true, missingProfileFields: ['项目经历', '教育背景'], offerSaveResume: false, offerStartInterview: false },
    }]
    state.connectionState = 'connecting'
    const wrapper = mountView()

    expect(wrapper.find('.profile-action-card').exists()).toBe(false)
    wrapper.unmount()

    state.connectionState = 'idle'
    state.resultCards = [...state.resultCards, {
      runId: 'run-2', sequence: 4, stage: 'profile-readiness', title: null, summary: null,
      payload: { collectingProfile: true, missingProfileFields: ['教育背景'], offerSaveResume: false, offerStartInterview: false },
      profileReadiness: { collectingProfile: true, missingProfileFields: ['教育背景'], offerSaveResume: false, offerStartInterview: false },
    }]
    const completedWrapper = mountView()
    await completedWrapper.vm.$nextTick()

    expect(completedWrapper.text()).toContain('还差 1 项资料')
    expect(completedWrapper.text()).not.toContain('项目经历')
  })

  it('routes a market result action to the job research workflow', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 40, runId: 'run-1', role: 'USER', content: '调研数据分析岗位', clientMessageKey: 'key-1' },
      { id: 41, runId: 'run-1', role: 'ASSISTANT', content: '岗位洞察已整理完成。', clientMessageKey: null },
    ]
    state.resultCards = [{
      runId: 'run-1', sequence: 3, stage: 'research', title: '岗位摘要', summary: null,
      payload: { mode: 'demo', requiredSkills: ['SQL'], preferredSkills: [], marketKeywords: ['分析'], summary: '岗位市场概览' },
      marketSummary: { mode: 'demo', requiredSkills: ['SQL'], preferredSkills: [], marketKeywords: ['分析'], summary: '岗位市场概览' },
    }]
    const wrapper = mountView()
    await wrapper.get('[data-test="market-action"]').trigger('click')
    expect(mocks.push).toHaveBeenCalledWith('/job-researches/new')
  })

  it('offers saving only for a structured resume optimization result', async () => {
    state.session = { sessionId: 91, resumeId: 12 }
    state.messages = [{ id: null, runId: 'run-optimize', role: 'ASSISTANT', content: '优化建议', clientMessageKey: null }]
    state.resultCards = [{
      runId: 'run-optimize', sequence: 3, stage: 'resume-optimization', title: '简历优化', summary: null,
      payload: {},
      conversationAnalysis: {
        analysisId: 31,
        mode: 'RESUME_OPTIMIZATION',
        resumeId: 12,
        jobResearchTaskId: null,
        data: {
          matchScore: 80, existingSkills: ['Java'], missingSkills: [], recommendations: [],
          optimizationChanges: [{
            id: 'change-1', kind: 'TEXT_REWRITE', section: 'PROJECTS', field: 'PROJECT_DESCRIPTION',
            label: '项目经历 1 · 描述',
            textRewrite: { entryIndex: 0, highlightIndex: null, before: '原项目描述', after: '优化后的项目描述' },
            skills: null, reorder: null,
          }],
        },
      },
    }]
    mocks.saveResumeOptimization.mockResolvedValue({ id: 13, title: 'Java 简历', versionNo: 2 })
    const wrapper = mountView()

    expect(wrapper.text()).toContain('应用 1 项并覆盖')
    await wrapper.findAll('.resume-analysis-save-actions button')[1].trigger('click')
    await flushPromises()

    expect(mocks.saveResumeOptimization).toHaveBeenCalledWith(31, {
      mode: 'NEW_VERSION', selectedChangeIds: ['change-1'],
    })
    expect(mocks.markResumeSaved).toHaveBeenCalledWith(13)

    wrapper.unmount()
    state.resultCards[0].conversationAnalysis.mode = 'JOB_MATCH_DIAGNOSIS'
    const diagnosisWrapper = mountView()
    expect(diagnosisWrapper.find('.resume-analysis-save').exists()).toBe(false)
  })

  it('routes a result with a linked research task to its detail page', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 40, runId: 'run-1', role: 'USER', content: '调研数据分析岗位', clientMessageKey: 'key-1' },
      { id: 41, runId: 'run-1', role: 'ASSISTANT', content: '岗位洞察已整理完成。', clientMessageKey: null },
    ]
    state.resultCards = [{
      runId: 'run-1', sequence: 3, stage: 'research', title: '岗位摘要', summary: null,
      payload: { mode: 'demo', requiredSkills: ['SQL'], preferredSkills: [], marketKeywords: [], summary: '岗位市场概览' },
      marketSummary: { mode: 'demo', requiredSkills: ['SQL'], preferredSkills: [], marketKeywords: [], summary: '岗位市场概览' },
      jobResearchTaskId: 18,
    }]
    const wrapper = mountView()
    await wrapper.get('[data-test="market-action"]').trigger('click')
    expect(mocks.push).toHaveBeenCalledWith({ path: '/job-researches/18', query: { conversationId: 91 } })
  })

  it('loads the identified conversation instead of rendering the welcome state', async () => {
    route.params = { id: '91' }
    mocks.activateRoute.mockImplementation(async () => {
      state.session = { sessionId: 91, resumeId: null }
      state.messages = [{ runId: 'run-1', content: '已恢复的准备建议' }]
    })
    const wrapper = mountView()
    await flushPromises()
    expect(mocks.activateRoute).toHaveBeenCalledWith(91)
    expect(wrapper.text()).toContain('已恢复的准备建议')
    expect(wrapper.find('.conversation-welcome').exists()).toBe(false)
  })

  it('resets an existing detail when navigating back to prepare', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [{ runId: 'run-1', content: 'Previous detail' }]
    mocks.resetConversation.mockImplementation(() => {
      state.session = null
      state.messages = []
    })
    const wrapper = mountView()
    await flushPromises()
    expect(mocks.resetConversation).toHaveBeenCalledOnce()
    expect(wrapper.find('.conversation-hero').exists()).toBe(true)
  })

  it('suppresses unknown result payloads and their market action', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.resultCards = [{ runId: 'run-1', sequence: 4, stage: 'research', title: '原始事件', summary: '安全摘要', payload: { untrusted: true } }]
    const wrapper = mountView()
    expect(wrapper.find('[data-test="market-action"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('安全摘要')
  })

  it('keeps the composer in the conversation layout flow', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [{ id: 41, runId: 'run-1', role: 'USER', content: '准备面试', clientMessageKey: 'key-1' }]
    const wrapper = mountView()
    expect(wrapper.find('.conversation-main > .conversation-scroll').exists()).toBe(true)
    expect(wrapper.find('.conversation-main > .composer-wrap').exists()).toBe(true)
  })

  it('shows a thinking indicator before the first assistant content arrives', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [{ id: 41, runId: 'run-1', role: 'USER', content: '怎么准备一面', clientMessageKey: 'key-1' }]
    state.connectionState = 'connecting'

    const wrapper = mountView()

    expect(wrapper.get('[data-test="thinking-indicator"]').text()).toContain('思考中')
  })

  it('offers copy actions and edits only the latest user message through the composer', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 41, runId: 'run-1', role: 'USER', content: '旧问题', clientMessageKey: 'key-1' },
      { id: null, runId: 'run-1', role: 'ASSISTANT', content: '旧回答', clientMessageKey: null },
    ]
    state.connectionState = 'done'
    mocks.editLatest.mockResolvedValue({ runId: 'run-2', messageId: 41, jobResearchTaskId: null })
    const wrapper = mountView()

    expect(wrapper.findAll('[data-test="copy-message"]')).toHaveLength(2)
    await wrapper.get('[data-test="edit-message"]').trigger('click')
    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('旧问题')
    await wrapper.get('textarea').setValue('修改后的问题')
    await wrapper.get('form').trigger('submit')

    expect(mocks.editLatest).toHaveBeenCalledWith(41, '修改后的问题')
  })

  it('renders same-millisecond optimistic messages with distinct stable keys', () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [
      { id: 1000, runId: 'local-user-1000', role: 'USER', content: '第一条', clientMessageKey: 'message-1000-1' },
      { id: 1000, runId: 'local-user-1000', role: 'USER', content: '第二条', clientMessageKey: 'message-1000-2' },
    ]

    const wrapper = mountView()
    const keys = wrapper.findAll('.conversation-thread article').map((message) => message.attributes('data-message-key'))

    expect(keys).toEqual(['client-message-1000-1', 'client-message-1000-2'])
    expect(new Set(keys).size).toBe(2)
  })

  it('keeps an assistant message DOM key stable as delta sequence advances', async () => {
    state.session = { sessionId: 91, resumeId: null }
    state.messages = [{ id: null, runId: 'run-answer', role: 'ASSISTANT', sequence: 1, content: 'First', clientMessageKey: null }]
    const wrapper = mountView()
    const firstMessage = wrapper.get('.conversation-thread article')

    expect(firstMessage.attributes('data-message-key')).toBe('assistant-run-answer')

    state.messages = [{ id: null, runId: 'run-answer', role: 'ASSISTANT', sequence: 2, content: 'First second', clientMessageKey: null }]
    wrapper.vm.$forceUpdate()
    await wrapper.vm.$nextTick()
    const updatedMessage = wrapper.get('.conversation-thread article')

    expect(updatedMessage.attributes('data-message-key')).toBe('assistant-run-answer')
    expect(updatedMessage.element).toBe(firstMessage.element)
  })

  it('offers a reload action when a detail request fails', async () => {
    route.params = { id: '404' }
    state.error = '会话不存在'
    const wrapper = mountView()
    await wrapper.get('[role="alert"] button').trigger('click')
    expect(mocks.load).toHaveBeenCalledWith(404)
  })

  it('links the sidebar interview item to the interview record route', () => {
    const wrapper = mount(ConversationSidebar, {
      props: {
        open: false,
        username: 'test',
        conversations: [
          { id: 11, title: '较新会话', status: 'ACTIVE', createdAt: '2026-07-23T10:00:00' },
          { id: 10, title: '较早会话', status: 'ACTIVE', createdAt: '2026-07-22T10:00:00' },
        ],
      },
      global: { stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } } },
    })
    expect(wrapper.get('a[href="/interviews"]').text()).toContain('面试记录')
    expect(wrapper.findAll('a[href^="/conversations/"]')).toHaveLength(2)
    expect(wrapper.get('aside').attributes('inert')).toBeDefined()
  })

  it('announces an agent error and retries through the store', async () => {
    state.error = '岗位信息暂时不可用'
    state.retryState = { runId: 'run-1', lastSequence: 4 }
    const wrapper = mountView()
    const alert = wrapper.get('[role="alert"]')
    expect(alert.text()).toContain('岗位信息暂时不可用')
    await alert.get('button').trigger('click')
    expect(mocks.retry).toHaveBeenCalledOnce()
  })

  it('sends with Enter and keeps a newline for Shift+Enter', async () => {
    state.session = { sessionId: 91, resumeId: null }
    const wrapper = mountView()
    const textarea = wrapper.get('textarea')
    await textarea.setValue('继续准备')
    await textarea.trigger('keydown', { key: 'Enter' })
    expect(mocks.send).toHaveBeenCalledWith(expect.objectContaining({ message: '继续准备' }))
    await textarea.trigger('keydown', { key: 'Enter', shiftKey: true })
    expect(mocks.send).toHaveBeenCalledTimes(1)
  })
})
