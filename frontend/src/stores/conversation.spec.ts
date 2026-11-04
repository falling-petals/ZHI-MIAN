import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const { cancelRun, createConversation, editLatestMessage, getConversation, listConversations, sendMessage, streamRun } = vi.hoisted(() => ({
  cancelRun: vi.fn(),
  createConversation: vi.fn(),
  editLatestMessage: vi.fn(),
  getConversation: vi.fn(),
  listConversations: vi.fn(),
  sendMessage: vi.fn(),
  streamRun: vi.fn(),
}))

vi.mock('../api/conversation', () => ({
  cancelRun,
  createConversation,
  editLatestMessage,
  getConversation,
  listConversations,
  sendMessage,
  streamRun,
}))

import { createConversationStreamState, reduceAgentEvent, useConversationStore } from './conversation'
import type { AgentEvent, ConversationDetail } from '../types/api'

function event(overrides: Partial<AgentEvent>): AgentEvent {
  return {
    runId: 'run-1',
    sequence: 1,
    type: 'MESSAGE_DELTA',
    stage: null,
    title: null,
    summary: null,
    tool: null,
    status: 'RUNNING',
    payload: null,
    timestamp: '2026-07-21T00:00:00Z',
    ...overrides,
  }
}

function deferred<T>() {
  let resolve!: (value: T | PromiseLike<T>) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((nextResolve, nextReject) => {
    resolve = nextResolve
    reject = nextReject
  })
  return { promise, resolve, reject }
}

describe('conversation stream reducer', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    getConversation.mockReset()
    listConversations.mockReset()
    createConversation.mockReset()
    cancelRun.mockReset()
    editLatestMessage.mockReset()
    sendMessage.mockReset()
    streamRun.mockReset()
    streamRun.mockReturnValue({ done: new Promise<void>(() => undefined), stop: vi.fn() })
  })

  it('starts the run returned by create without sending the first message twice', async () => {
    createConversation.mockResolvedValue({
      sessionId: 7,
      status: 'RUNNING',
      targetRole: 'Java backend engineer',
      city: 'Shanghai',
      resumeId: null,
      runId: 'run-create',
      jobResearchTaskId: 88,
    })
    const store = useConversationStore()

    await store.create({ message: 'Research Java roles', resumeId: null, idempotencyKey: 'create-key' })

    expect(sendMessage).not.toHaveBeenCalled()
    expect(streamRun).toHaveBeenCalledWith(7, 'run-create', expect.any(Function), { lastSequence: 0 })
    expect(store.activeRunId).toBe('run-create')
    expect(store.connectionState).toBe('connecting')
  })

  it('keeps the create stream active for its route and hydrates a different conversation', async () => {
    const stop = vi.fn()
    streamRun.mockReturnValue({ done: new Promise<void>(() => undefined), stop })
    createConversation.mockResolvedValue({
      sessionId: 7,
      status: 'RUNNING',
      targetRole: 'Java backend engineer',
      city: 'Shanghai',
      resumeId: null,
      runId: 'run-create',
      jobResearchTaskId: 88,
    })
    const store = useConversationStore()
    await store.create({ message: 'Research Java roles', resumeId: null })

    await store.activateRoute(7)

    expect(getConversation).not.toHaveBeenCalled()
    expect(stop).not.toHaveBeenCalled()
    expect(store.activeRunId).toBe('run-create')
    expect(store.connectionState).toBe('connecting')

    getConversation.mockResolvedValue({
      session: { sessionId: 8, status: 'ACTIVE', targetRole: 'Analyst', city: null, resumeId: null },
      messages: [], activities: [], resultCards: [],
    })
    await store.activateRoute(8)

    expect(getConversation).toHaveBeenCalledWith(8)
    expect(stop).toHaveBeenCalledOnce()
    expect(store.session?.sessionId).toBe(8)
  })

  it('reduces a complete agent event flow without clearing prior content on error', () => {
    let state = createConversationStreamState()
    state = reduceAgentEvent(state, event({ sequence: 1, summary: 'First ' }))
    state = reduceAgentEvent(state, event({ sequence: 2, summary: 'answer' }))
    state = reduceAgentEvent(state, event({ sequence: 3, type: 'TOOL_STARTED', tool: 'job-search', title: 'Searching' }))
    state = reduceAgentEvent(state, event({ sequence: 4, type: 'TOOL_FINISHED', tool: 'job-search', status: 'SUCCEEDED' }))
    state = reduceAgentEvent(state, event({
      sequence: 5,
      type: 'RESULT_CARD',
      title: 'Market summary',
      status: 'SUCCEEDED',
      payload: { mode: 'demo', requiredSkills: ['Java'], preferredSkills: [], marketKeywords: [], summary: 'Structured' },
    }))
    state = reduceAgentEvent(state, event({ sequence: 6, type: 'ERROR', status: 'FAILED', summary: 'Temporary failure' }))

    expect(state.messages).toEqual([{ id: null, runId: 'run-1', role: 'ASSISTANT', content: 'First answer', sequence: 2, clientMessageKey: null }])
    expect(state.activities).toEqual([])
    expect(state.resultCards).toEqual([
      expect.objectContaining({ title: 'Market summary', payload: expect.objectContaining({ requiredSkills: ['Java'] }) }),
      expect.objectContaining({ stage: 'run-failure', summary: 'Temporary failure' }),
    ])
    expect(state.error).toBeNull()
    expect(state.connectionState).toBe('retryable')

    state = reduceAgentEvent(state, event({ sequence: 7, type: 'DONE', status: 'DONE' }))
    expect(state.connectionState).toBe('done')
  })

  it('hydrates an identified conversation and replaces prior stream history', async () => {
    getConversation.mockResolvedValue({
      session: { sessionId: 91, status: 'ACTIVE', targetRole: 'Analyst', city: null, resumeId: null },
      messages: [{ id: null, runId: 'run-1', role: 'ASSISTANT', sequence: 2, clientMessageKey: null, content: 'Restored answer' }],
      activities: [{ runId: 'run-1', tool: null, title: 'Research', summary: 'Complete', status: 'succeeded' }],
      resultCards: [],
    })
    const store = useConversationStore()
    store.state.messages = [{ id: null, runId: 'stale', role: 'USER', content: 'Do not preserve', clientMessageKey: null }]

    await store.load(91)

    expect(getConversation).toHaveBeenCalledWith(91)
    expect(store.session).toMatchObject({ sessionId: 91 })
    expect(store.messages).toEqual([{
      id: null,
      runId: 'run-1',
      role: 'ASSISTANT',
      sequence: 2,
      clientMessageKey: null,
      content: 'Restored answer',
    }])
    expect(store.activities).toHaveLength(1)
  })

  it('keeps interleaved user and assistant messages in sequence order', () => {
    let state = createConversationStreamState()
    state.messages = [{ id: 1, role: 'USER', sequence: 1, runId: 'run-user', content: 'Question', clientMessageKey: null }]
    state = reduceAgentEvent(state, event({ runId: 'run-a', sequence: 2, summary: 'Answer part 1' }))
    state.messages = [...state.messages, {
      id: 2,
      role: 'USER',
      sequence: 3,
      runId: 'run-user-2',
      content: 'Follow up',
      clientMessageKey: null,
    }]
    state = reduceAgentEvent(state, event({ runId: 'run-b', sequence: 4, summary: 'Answer part 2' }))
    expect(state.messages.map(({ role, content }) => ({ role, content }))).toEqual([
      { role: 'USER', content: 'Question' },
      { role: 'ASSISTANT', content: 'Answer part 1' },
      { role: 'USER', content: 'Follow up' },
      { role: 'ASSISTANT', content: 'Answer part 2' },
    ])
  })

  it('locks create and send requests while a POST is pending, then unlocks on failure', async () => {
    const request = deferred<any>()
    createConversation.mockReturnValue(request.promise)
    const store = useConversationStore()
    const firstCreate = store.create({ message: 'First', resumeId: null })
    expect(store.isSubmitting).toBe(true)
    expect(await store.create({ message: 'Duplicate', resumeId: null })).toBeNull()
    request.resolve({ sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null })
    await firstCreate
    expect(store.isSubmitting).toBe(false)

    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    const sendRequest = deferred<any>()
    sendMessage.mockReturnValue(sendRequest.promise)
    const firstSend = store.send({ message: 'Follow up' })
    expect(store.isSubmitting).toBe(true)
    expect(await store.send({ message: 'Duplicate follow up' })).toBeNull()
    sendRequest.reject(new Error('offline'))
    await expect(firstSend).resolves.toBeNull()
    expect(store.isSubmitting).toBe(false)
  })

  it('uses idempotency keys as optimistic identities without sending a second request key', async () => {
    createConversation.mockResolvedValue({ sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null })
    const store = useConversationStore()
    await store.create({ message: 'Stable draft', resumeId: null })
    const key = store.messages[0].clientMessageKey
    expect(key).toMatch(/^message-/)
    expect(createConversation).toHaveBeenCalledWith({ message: 'Stable draft', resumeId: null, idempotencyKey: key })
    expect(createConversation.mock.calls[0][0]).not.toHaveProperty('clientMessageKey')

    sendMessage.mockResolvedValue({ runId: 'run-send', jobResearchTaskId: null })
    await store.send({ message: 'Follow up', idempotencyKey: 'send-key' })
    expect(sendMessage).toHaveBeenCalledWith(7, { message: 'Follow up', idempotencyKey: 'send-key' })
    expect(sendMessage.mock.calls[0][1]).not.toHaveProperty('clientMessageKey')
    expect(store.messages).toContainEqual(expect.objectContaining({ content: 'Follow up', clientMessageKey: 'send-key' }))

    getConversation.mockResolvedValue({
      session: { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [{ id: 44, runId: 'server', role: 'USER', sequence: 1, clientMessageKey: key, content: 'Stable draft' }],
      activities: [], resultCards: [],
    })
    await store.load(7)
    expect(store.messages.filter((message) => message.clientMessageKey === key)).toHaveLength(1)
  })

  it('turns create and send HTTP failures into visible retryable state without throwing', async () => {
    createConversation.mockRejectedValueOnce(new Error('create offline'))
    const store = useConversationStore()
    await expect(store.create({ message: 'Keep this draft', resumeId: null })).resolves.toBeNull()
    expect(store.error).toContain('create offline')
    expect(store.connectionState).toBe('retryable')
    expect(store.messages).toEqual([expect.objectContaining({ role: 'USER', content: 'Keep this draft' })])
    expect(store.retryDraft).not.toBeNull()

    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockRejectedValueOnce(new Error('send offline'))
    await expect(store.send({ message: 'Keep this follow up' })).resolves.toBeNull()
    expect(store.error).toContain('send offline')
    expect(store.connectionState).toBe('retryable')
    expect(store.retryDraft).not.toBeNull()
  })

  it('silently ignores a stale create rejection after reset without unlocking a newer submit', async () => {
    const oldRequest = deferred<any>()
    const newRequest = deferred<any>()
    createConversation.mockReturnValueOnce(oldRequest.promise).mockReturnValueOnce(newRequest.promise)
    const store = useConversationStore()
    const oldCreate = store.create({ message: 'Old create', resumeId: null })
    store.resetConversation()
    const newCreate = store.create({ message: 'New create', resumeId: null })

    oldRequest.reject(new Error('stale create failure'))
    await oldCreate
    expect(store.error).toBeNull()
    expect(store.retryDraft).toBeNull()
    expect(store.isSubmitting).toBe(true)

    newRequest.resolve({ sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null })
    await newCreate
    expect(store.session?.sessionId).toBe(8)
    expect(store.isSubmitting).toBe(false)
  })

  it('silently ignores a stale send rejection after loading another conversation', async () => {
    const oldRequest = deferred<any>()
    sendMessage.mockReturnValue(oldRequest.promise)
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    const oldSend = store.send({ message: 'Old send' })
    getConversation.mockResolvedValue({
      session: { sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [], activities: [], resultCards: [],
    })
    await store.load(8)

    oldRequest.reject(new Error('stale send failure'))
    await oldSend
    expect(store.session?.sessionId).toBe(8)
    expect(store.error).toBeNull()
    expect(store.retryDraft).toBeNull()
  })

  it('does not retry a failed draft after another conversation is loaded', async () => {
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockRejectedValueOnce(new Error('send offline'))
    await store.send({ message: 'Conversation A draft' })
    getConversation.mockResolvedValue({
      session: { sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [], activities: [], resultCards: [],
    })
    await store.load(8)
    sendMessage.mockClear()

    expect(await store.retryLast()).toBeNull()
    expect(sendMessage).not.toHaveBeenCalled()
    expect(store.retryDraft).toBeNull()
  })

  it('does not start an old stream after the active session changes', async () => {
    const request = deferred<any>()
    sendMessage.mockReturnValue(request.promise)
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    const pending = store.send({ message: 'Old session' })
    store.state.session = { sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    request.resolve({ runId: 'run-old', jobResearchTaskId: 4 })
    await pending
    expect(streamRun).not.toHaveBeenCalled()
  })

  it('guards retry requests against double clicks and stale sessions', async () => {
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValueOnce({ runId: 'run-old', jobResearchTaskId: null })
    await store.send({ message: 'Original' })
    store.state.retry = { runId: 'run-old', lastSequence: 2 }
    const retryRequest = deferred<any>()
    sendMessage.mockReturnValue(retryRequest.promise)

    const firstRetry = store.retry()
    expect(store.isSubmitting).toBe(true)
    expect(await store.retry()).toBeNull()
    store.state.session = { sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    retryRequest.resolve({ runId: 'run-retry', jobResearchTaskId: 19 })
    await firstRetry

    expect(streamRun).toHaveBeenCalledTimes(1)
    expect(store.isSubmitting).toBe(false)
  })

  it('normalizes hydrated result cards with the same market payload guard as stream events', async () => {
    getConversation.mockResolvedValue({
      session: { sessionId: 91, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [], activities: [],
      resultCards: [
        { runId: 'run-1', sequence: 1, stage: null, title: 'Known', summary: null, payload: { mode: 'demo', requiredSkills: ['SQL'], preferredSkills: [], marketKeywords: [], summary: 'Known payload' }, marketSummary: { mode: 'unsafe' } },
        { runId: 'run-1', sequence: 2, stage: null, title: 'Unknown', summary: 'Safe summary', payload: { unsafe: true } },
        { runId: 'run-1', sequence: 3, stage: null, title: 'Invalid collection', summary: 'Safe invalid summary', payload: { mode: 'demo', requiredSkills: [{ name: 'SQL' }], preferredSkills: [], marketKeywords: [], summary: 'Invalid payload' } },
      ],
    })
    const store = useConversationStore()

    await store.load(91)

    expect(store.resultCards[0].marketSummary).toMatchObject({ requiredSkills: ['SQL'] })
    expect(store.resultCards[1].marketSummary).toBeUndefined()
    expect(store.resultCards[2].marketSummary).toBeUndefined()
  })

  it('does not deduplicate equal user text without a stable message identity', async () => {
    getConversation.mockResolvedValue({
      session: { sessionId: 91, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [
        { id: 101, runId: 'server-1', role: 'USER', sequence: 1, content: '相同目标' },
        { id: 102, runId: 'server-2', role: 'USER', sequence: 3, content: '相同目标' },
      ], activities: [], resultCards: [],
    })
    const store = useConversationStore()

    await store.load(91)

    expect(store.messages.filter((message) => message.role === 'USER')).toHaveLength(2)
  })

  it('hydrates historical user messages with nullable persisted identities', async () => {
    const detail: ConversationDetail = {
      session: { sessionId: 91, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [
        { id: null, runId: null, role: 'USER', sequence: 1, clientMessageKey: null, content: 'Legacy question' },
        { id: 102, runId: null, role: 'USER', sequence: 2, clientMessageKey: null, content: 'Legacy follow up' },
      ],
      activities: [],
      resultCards: [],
    }
    getConversation.mockResolvedValue(detail)
    const store = useConversationStore()

    await store.load(91)

    expect(store.messages).toEqual([
      expect.objectContaining({ id: null, runId: null, clientMessageKey: null, content: 'Legacy question' }),
      expect.objectContaining({ id: 102, runId: null, clientMessageKey: null, content: 'Legacy follow up' }),
    ])
  })

  it('ignores a slower detail response after a newer conversation load starts', async () => {
    const first = deferred<any>()
    const second = deferred<any>()
    getConversation.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const store = useConversationStore()
    const firstLoad = store.load(1)
    const secondLoad = store.load(2)
    second.resolve({ session: { sessionId: 2, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }, messages: [], activities: [], resultCards: [] })
    await secondLoad
    first.resolve({ session: { sessionId: 1, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }, messages: [], activities: [], resultCards: [] })
    await firstLoad

    expect(store.session).toMatchObject({ sessionId: 2 })
  })

  it('does not commit a deferred detail after load cancellation', async () => {
    const detail = deferred<any>()
    getConversation.mockReturnValue(detail.promise)
    const store = useConversationStore()
    const loading = store.load(9)
    store.cancelLoad()
    detail.resolve({ session: { sessionId: 9, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }, messages: [], activities: [], resultCards: [] })
    await loading

    expect(store.session?.sessionId).not.toBe(9)
    expect(store.isLoading).toBe(false)
  })

  it('ignores duplicate and older event sequences independently for each run', () => {
    let state = createConversationStreamState()
    state = reduceAgentEvent(state, event({ runId: 'run-1', sequence: 3, summary: 'new' }))
    state = reduceAgentEvent(state, event({ runId: 'run-1', sequence: 3, summary: 'duplicate' }))
    state = reduceAgentEvent(state, event({ runId: 'run-1', sequence: 2, summary: 'old' }))
    state = reduceAgentEvent(state, event({ runId: 'run-2', sequence: 1, summary: 'other' }))

    expect(state.messages).toEqual([
      { id: null, runId: 'run-1', role: 'ASSISTANT', content: 'new', sequence: 3, clientMessageKey: null },
      { id: null, runId: 'run-2', role: 'ASSISTANT', content: 'other', sequence: 1, clientMessageKey: null },
    ])
    expect(state.lastSequence).toEqual({ 'run-1': 3, 'run-2': 1 })
  })

  it('keeps unknown result payloads safe to render', () => {
    const state = reduceAgentEvent(createConversationStreamState(), event({
      type: 'RESULT_CARD',
      sequence: 1,
      payload: { unrecognized: true },
    }))

    expect(state.resultCards).toEqual([expect.objectContaining({ payload: { unrecognized: true } })])
  })

  it('normalizes NONE profile readiness without treating it as an unknown card', () => {
    const state = reduceAgentEvent(createConversationStreamState(), event({
      type: 'RESULT_CARD',
      stage: 'profile-readiness',
      payload: {
        collectingProfile: false,
        missingProfileFields: [],
        offerSaveResume: true,
        offerStartInterview: false,
        materialIntent: 'NONE',
        existingResumeId: 9,
      },
    }))

    expect(state.resultCards[0].profileReadiness).toMatchObject({ offerSaveResume: true })
    expect(state.resultCards[0].profileReadiness?.materialIntent).toBeUndefined()
  })

  it('merges repeated agent status updates for the same run and stage', () => {
    let state = reduceAgentEvent(createConversationStreamState(), event({
      type: 'AGENT_STATUS',
      sequence: 1,
      stage: 'research',
      title: 'Preparing',
      summary: 'Collecting sources',
    }))
    state = reduceAgentEvent(state, event({
      type: 'AGENT_STATUS',
      sequence: 2,
      stage: 'research',
      title: 'Summarizing',
      summary: 'Preparing the result',
    }))

    expect(state.activities).toEqual([
      expect.objectContaining({ title: 'Summarizing', summary: 'Preparing the result', status: 'running' }),
    ])
  })

  it('keeps server conversation ordering stable when an older conversation is opened', async () => {
    listConversations.mockResolvedValue({
      items: [
        { id: 20, title: '最新会话', status: 'ACTIVE', createdAt: '2026-07-23T10:00:00' },
        { id: 11, title: '较早会话', status: 'ACTIVE', createdAt: '2026-07-22T10:00:00' },
      ],
      nextCursor: null,
      hasMore: false,
    })
    getConversation.mockResolvedValue({
      session: { sessionId: 11, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [], activities: [], resultCards: [],
    })
    const store = useConversationStore()

    await store.loadConversationSummaries()
    await store.load(11)

    expect(store.conversationSummaries.map((summary) => summary.id)).toEqual([20, 11])
  })

  it('clears active conversation and summaries for an authentication reset', async () => {
    listConversations.mockResolvedValue({
      items: [{ id: 20, title: 'Current conversation', status: 'ACTIVE', createdAt: '2026-07-23T10:00:00' }],
      nextCursor: null,
      hasMore: false,
    })
    const store = useConversationStore()
    store.state.session = { sessionId: 20, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    await store.loadConversationSummaries()

    store.resetForAuth()

    expect(store.session).toBeNull()
    expect(store.conversationSummaries).toEqual([])
  })

  it('appends a cursor page and removes duplicate conversation ids', async () => {
    listConversations
      .mockResolvedValueOnce({
        items: [
          { id: 20, title: '最新会话', status: 'ACTIVE', createdAt: '2026-07-23T10:00:00' },
          { id: 19, title: '第二条', status: 'ACTIVE', createdAt: '2026-07-22T10:00:00' },
        ],
        nextCursor: 'cursor-1',
        hasMore: true,
      })
      .mockResolvedValueOnce({
        items: [
          { id: 19, title: '重复项', status: 'ACTIVE', createdAt: '2026-07-22T10:00:00' },
          { id: 18, title: '更早会话', status: 'ACTIVE', createdAt: '2026-07-21T10:00:00' },
        ],
        nextCursor: null,
        hasMore: false,
      })
    const store = useConversationStore()

    await store.loadConversationSummaries()
    await store.loadMoreConversationSummaries()

    expect(listConversations).toHaveBeenNthCalledWith(1, null, 20)
    expect(listConversations).toHaveBeenNthCalledWith(2, 'cursor-1', 20)
    expect(store.conversationSummaries.map((item) => item.id)).toEqual([20, 19, 18])
    expect(store.conversationSummaryHasMore).toBe(false)
  })

  it('retries a failed agent run by sending its original message as a new run', async () => {
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValue({ runId: 'run-old', jobResearchTaskId: null })
    await store.send({ message: 'Research Java roles', idempotencyKey: 'original-key' })
    store.state = reduceAgentEvent(store.state, event({ runId: 'run-old', type: 'MESSAGE_DELTA', sequence: 1, summary: 'Partial answer' }))
    store.state = reduceAgentEvent(store.state, event({
      runId: 'run-old',
      type: 'RESULT_CARD',
      sequence: 2,
      payload: { mode: 'demo', requiredSkills: ['Java'], preferredSkills: [], marketKeywords: [], summary: 'Structured' },
    }))
    store.state = reduceAgentEvent(store.state, event({ runId: 'run-old', type: 'ERROR', sequence: 3, status: 'FAILED' }))
    store.state = reduceAgentEvent(store.state, event({ runId: 'run-old', type: 'DONE', sequence: 4, status: 'DONE' }))
    sendMessage.mockResolvedValue({ runId: 'run-new', jobResearchTaskId: 12 })

    await store.retry()

    expect(sendMessage).toHaveBeenLastCalledWith(7, expect.objectContaining({
      message: 'Research Java roles',
      idempotencyKey: expect.any(String),
    }))
    expect(sendMessage.mock.calls[1][1].idempotencyKey).not.toBe('original-key')
    expect(store.activeRunId).toBe('run-new')
    expect(store.state.lastSequence['run-old']).toBe(4)
    expect(store.messages).toEqual(expect.arrayContaining([
      expect.objectContaining({ runId: 'run-old', role: 'ASSISTANT', content: 'Partial answer' }),
      expect.objectContaining({ role: 'USER', content: 'Research Java roles' }),
    ]))
    expect(store.resultCards).toHaveLength(2)
  })

  it('keeps the run retryable when the retry request is rejected', async () => {
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValueOnce({ runId: 'run-old', jobResearchTaskId: null })
    await store.send({ message: 'Research Java roles', idempotencyKey: 'original-key' })
    store.state = reduceAgentEvent(store.state, event({ runId: 'run-old', type: 'ERROR', sequence: 3, status: 'FAILED' }))
    sendMessage.mockRejectedValueOnce(new Error('Request failed (HTTP 500)'))

    await expect(store.retry()).resolves.toBeNull()

    expect(store.error).toContain('HTTP 500')
    expect(store.connectionState).toBe('retryable')
    expect(store.retryState).toEqual({ runId: 'run-old', lastSequence: 3 })
    expect(store.isSubmitting).toBe(false)
  })

  it('silently ignores a stale retry rejection without unlocking a newer submission', async () => {
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValueOnce({ runId: 'run-old', jobResearchTaskId: null })
    await store.send({ message: 'Old research', idempotencyKey: 'original-key' })
    store.state = reduceAgentEvent(store.state, event({ runId: 'run-old', type: 'ERROR', sequence: 3, status: 'FAILED' }))
    const retryRequest = deferred<any>()
    sendMessage.mockReturnValueOnce(retryRequest.promise)
    const oldRetry = store.retry()
    getConversation.mockResolvedValue({
      session: { sessionId: 8, status: 'ACTIVE', targetRole: null, city: null, resumeId: null },
      messages: [], activities: [], resultCards: [],
    })
    await store.load(8)
    const newRequest = deferred<any>()
    sendMessage.mockReturnValueOnce(newRequest.promise)
    const newSend = store.send({ message: 'New research' })

    retryRequest.reject(new Error('stale retry failure'))
    await expect(oldRetry).resolves.toBeNull()
    expect(store.error).toBeNull()
    expect(store.retryState).toBeNull()
    expect(store.isSubmitting).toBe(true)

    newRequest.resolve({ runId: 'run-new', jobResearchTaskId: null })
    await newSend
    expect(store.isSubmitting).toBe(false)
  })

  it('ignores late events and failures from an older stream generation', async () => {
    const streams: Array<{
      runId: string
      onEvent: (event: AgentEvent) => void
      done: ReturnType<typeof deferred<void>>
    }> = []
    streamRun.mockImplementation((_conversationId: number, runId: string, onEvent: (event: AgentEvent) => void) => {
      const done = deferred<void>()
      streams.push({ runId, onEvent, done })
      return { done: done.promise, stop: vi.fn() }
    })
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValueOnce({ runId: 'run-a', jobResearchTaskId: null })
    sendMessage.mockResolvedValueOnce({ runId: 'run-b', jobResearchTaskId: null })

    await store.send({ message: 'First' })
    await store.send({ message: 'Second' })
    streams[0].onEvent(event({ runId: 'run-a', sequence: 1, summary: 'late' }))
    streams[0].done.reject(new Error('late failure'))
    await Promise.resolve()

    expect(store.activeRunId).toBe('run-b')
    expect(store.connectionState).toBe('connecting')
    expect(store.messages).toEqual(expect.arrayContaining([
      expect.objectContaining({ role: 'USER', content: 'First' }),
      expect.objectContaining({ role: 'USER', content: 'Second' }),
    ]))
  })

  it('cancels the server run before closing the local stream', async () => {
    const stop = vi.fn()
    streamRun.mockReturnValue({ done: new Promise<void>(() => undefined), stop })
    const cancellation = deferred<void>()
    cancelRun.mockReturnValue(cancellation.promise)
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValue({ runId: 'run-1', jobResearchTaskId: null })
    await store.send({ message: 'Research' })
    store.state = reduceAgentEvent(store.state, event({ sequence: 1, summary: 'Saved response' }))
    store.state.reconnect = { runId: 'run-1', lastSequence: 1 }

    const stopping = store.stop()

    expect(cancelRun).toHaveBeenCalledWith(7, 'run-1')
    expect(stop).not.toHaveBeenCalled()
    cancellation.resolve()
    await stopping

    expect(stop).toHaveBeenCalledOnce()
    expect(store.connectionState).toBe('idle')
    expect(store.activeRunId).toBeNull()
    expect(store.reconnectState).toBeNull()
    expect(store.messages).toEqual(expect.arrayContaining([
      expect.objectContaining({ runId: 'run-1', role: 'ASSISTANT', content: 'Saved response' }),
      expect.objectContaining({ role: 'USER', content: 'Research' }),
    ]))
  })

  it('edits the latest user message, removes the old run output, and starts the replacement run', async () => {
    const oldStop = vi.fn()
    streamRun.mockReturnValueOnce({ done: new Promise<void>(() => undefined), stop: oldStop })
      .mockReturnValueOnce({ done: new Promise<void>(() => undefined), stop: vi.fn() })
    const store = useConversationStore()
    store.state.session = { sessionId: 7, status: 'ACTIVE', targetRole: null, city: null, resumeId: null }
    sendMessage.mockResolvedValue({ runId: 'run-old', jobResearchTaskId: null, messageId: 41 })
    await store.send({ message: '旧问题', idempotencyKey: 'old-key' })
    store.state.messages.push({ id: null, runId: 'run-old', role: 'ASSISTANT', content: '旧回答', clientMessageKey: null })
    store.state.activities = [{ runId: 'run-old', tool: null, title: '思考', summary: null, status: 'running' }]
    store.state.resultCards = [{ runId: 'run-old', sequence: 2, stage: null, title: null, summary: null, payload: null }]
    editLatestMessage.mockResolvedValue({ runId: 'run-new', jobResearchTaskId: null, messageId: 41 })

    await store.editLatest(41, '修改后的问题')

    expect(editLatestMessage).toHaveBeenCalledWith(7, 41, expect.objectContaining({
      message: '修改后的问题',
      idempotencyKey: expect.stringMatching(/^edit-/),
    }))
    expect(oldStop).toHaveBeenCalledOnce()
    expect(store.messages).toEqual([
      expect.objectContaining({ id: 41, runId: 'run-new', role: 'USER', content: '修改后的问题' }),
    ])
    expect(store.activities).toEqual([])
    expect(store.resultCards).toEqual([])
    expect(store.activeRunId).toBe('run-new')
  })
})
