import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { errorMessage } from '../api/http'
import {
  cancelRun,
  createConversation,
  editLatestMessage,
  getConversation,
  listConversations,
  sendMessage,
  streamRun,
} from '../api/conversation'
import type {
  AgentEvent,
  ConversationAnalysisResultPayload,
  ConversationDetail,
  ConversationSession,
  ConversationSummary,
  ConversationWorkflow,
  CreateConversationRequest,
  MarketSummaryResultPayload,
  ProfileReadinessResultPayload,
  ResumeAnalysisData,
  ResultCard,
  SendConversationMessageRequest,
  SendConversationMessageResponse,
} from '../types/api'

export type ConversationConnectionState = 'idle' | 'connecting' | 'streaming' | 'retryable' | 'done'

export interface ConversationMessage {
  id: number | null
  runId: string | null
  role: 'USER' | 'ASSISTANT'
  content: string
  sequence?: number
  clientMessageKey: string | null
}

export interface ConversationActivity {
  runId: string
  tool: string | null
  title: string | null
  summary: string | null
  status: 'running' | 'succeeded'
}

export interface ConversationRetry {
  runId: string
  lastSequence: number
}

type ConversationRetryDraft =
  | { kind: 'create'; request: CreateConversationRequest; ownerConversationId: null; ownerGeneration: number }
  | { kind: 'send'; request: SendConversationMessageRequest; ownerConversationId: number; ownerGeneration: number }

export interface ConversationStreamState {
  session: ConversationSession | null
  messages: ConversationMessage[]
  activities: ConversationActivity[]
  resultCards: ResultCard[]
  activeRunId: string | null
  lastSequence: Record<string, number>
  connectionState: ConversationConnectionState
  error: string | null
  retry: ConversationRetry | null
  reconnect: ConversationRetry | null
}

export function createConversationStreamState(): ConversationStreamState {
  return {
    session: null,
    messages: [],
    activities: [],
    resultCards: [],
    activeRunId: null,
    lastSequence: {},
    connectionState: 'idle',
    error: null,
    retry: null,
    reconnect: null,
  }
}

export function reduceAgentEvent(state: ConversationStreamState, event: AgentEvent, jobResearchTaskId?: number | null): ConversationStreamState {
  const lastSequence = state.lastSequence[event.runId]
  if (lastSequence !== undefined && event.sequence <= lastSequence) return state

  const next: ConversationStreamState = {
    ...state,
    activeRunId: event.runId,
    lastSequence: { ...state.lastSequence, [event.runId]: event.sequence },
    connectionState: state.connectionState === 'idle' || state.connectionState === 'connecting'
      ? 'streaming'
      : state.connectionState,
  }

  if (event.type === 'MESSAGE_DELTA') {
    const content = event.summary ?? ''
    let messageIndex = -1
    for (let index = next.messages.length - 1; index >= 0; index -= 1) {
      if (next.messages[index].runId === event.runId && next.messages[index].role === 'ASSISTANT') {
        messageIndex = index
        break
      }
    }
    next.messages = messageIndex >= 0
      ? next.messages.map((message, index) => index === messageIndex
        ? { ...message, content: message.content + content, sequence: event.sequence }
        : message)
      : [...next.messages, {
        id: null,
        runId: event.runId,
        role: 'ASSISTANT',
        content,
        sequence: event.sequence,
        clientMessageKey: null,
      }]
    return next
  }

  if (event.type === 'TOOL_STARTED') {
    next.activities = [...next.activities, activityFrom(event, 'running')]
    return next
  }

  if (event.type === 'AGENT_STATUS') {
    const index = findActivity(next.activities, event)
    next.activities = index < 0
      ? [...next.activities, activityFrom(event, 'running')]
      : next.activities.map((activity, current) => current === index
        ? activityFrom(event, 'running')
        : activity)
    return next
  }

  if (event.type === 'TOOL_FINISHED') {
    const index = findActivity(next.activities, event)
    next.activities = index < 0
      ? [...next.activities, activityFrom(event, 'succeeded')]
      : next.activities.map((activity, current) => current === index
        ? { ...activity, title: event.title ?? activity.title, summary: event.summary ?? activity.summary, status: 'succeeded' }
        : activity)
    return next
  }

  if (event.type === 'RESULT_CARD') {
    const card = resultCardFrom(event, jobResearchTaskId)
    next.resultCards = [...next.resultCards, card]
    if (card.profileReadiness?.savedResumeId && next.session) {
      next.session = { ...next.session, resumeId: card.profileReadiness.savedResumeId }
    }
    return next
  }

  if (event.type === 'ERROR') {
    next.resultCards = [...next.resultCards, {
      runId: event.runId,
      sequence: event.sequence,
      stage: 'run-failure',
      title: event.title,
      summary: event.summary,
      payload: event.payload,
      ...(jobResearchTaskId !== undefined ? { jobResearchTaskId } : {}),
    }]
    next.activities = next.activities.filter((activity) => activity.runId !== event.runId)
    next.error = null
    next.connectionState = 'retryable'
    next.retry = { runId: event.runId, lastSequence: event.sequence }
    return next
  }

  if (event.type === 'DONE') {
    next.connectionState = 'done'
    return next
  }

  return next
}

function activityFrom(event: AgentEvent, status: ConversationActivity['status']): ConversationActivity {
  return {
    runId: event.runId,
    tool: event.tool,
    title: event.title,
    summary: event.summary,
    status,
  }
}

function findActivity(activities: ConversationActivity[], event: AgentEvent): number {
  for (let index = activities.length - 1; index >= 0; index -= 1) {
    const activity = activities[index]
    if (activity.runId === event.runId && activity.tool === event.tool && activity.status === 'running') return index
  }
  return -1
}

function resultCardFrom(event: AgentEvent, jobResearchTaskId?: number | null): ResultCard {
  const payload = event.payload
  const profileReadiness = event.stage === 'profile-readiness' ? profileReadinessFrom(payload) : undefined
  const conversationAnalysis = conversationAnalysisFrom(event.stage, payload)
  const payloadTaskId = isMarketSummaryPayload(payload)
    ? payload.jobResearchTaskId
    : conversationAnalysis?.jobResearchTaskId
  const resolvedTaskId = jobResearchTaskId ?? payloadTaskId
  return {
    runId: event.runId,
    sequence: event.sequence,
    stage: event.stage,
    title: event.title,
    summary: event.summary,
    payload,
    ...(resolvedTaskId !== undefined ? { jobResearchTaskId: resolvedTaskId } : {}),
    ...(isMarketSummaryPayload(payload) ? { marketSummary: payload } : {}),
    ...(profileReadiness ? { profileReadiness } : {}),
    ...(conversationAnalysis
      ? { conversationAnalysis, resumeAnalysis: conversationAnalysis.data }
      : {}),
  }
}

function normalizeResultCard(card: ResultCard): ResultCard {
  const {
    marketSummary: _marketSummary,
    profileReadiness: _profileReadiness,
    conversationAnalysis: _conversationAnalysis,
    resumeAnalysis: _resumeAnalysis,
    ...base
  } = card
  const profileReadiness = card.stage === 'profile-readiness' ? profileReadinessFrom(card.payload) : undefined
  const conversationAnalysis = conversationAnalysisFrom(card.stage, card.payload)
  return {
    ...base,
    ...(isMarketSummaryPayload(card.payload) ? { marketSummary: card.payload } : {}),
    ...(profileReadiness ? { profileReadiness } : {}),
    ...(conversationAnalysis
      ? { conversationAnalysis, resumeAnalysis: conversationAnalysis.data }
      : {}),
  }
}

function conversationAnalysisFrom(stage: string | null, payload: Record<string, unknown> | null): ConversationAnalysisResultPayload | undefined {
  if (stage === 'resume-analysis' && isResumeAnalysisPayload(payload)) {
    return {
      mode: 'RESUME_OPTIMIZATION',
      ...(isId(payload.analysisId) ? { analysisId: payload.analysisId } : {}),
      resumeId: isId(payload.resumeId) ? payload.resumeId : 0,
      jobResearchTaskId: null,
      data: payload,
    }
  }
  if (stage !== 'resume-optimization' && stage !== 'job-match-diagnosis') return undefined
  if (payload === null || !isResumeAnalysisPayload(payload.data) || !isId(payload.resumeId)) return undefined
  const expectedMode = stage === 'resume-optimization' ? 'RESUME_OPTIMIZATION' : 'JOB_MATCH_DIAGNOSIS'
  if (payload.mode !== expectedMode) return undefined
  if (payload.jobResearchTaskId !== null && !isId(payload.jobResearchTaskId)) return undefined
  return {
    mode: expectedMode,
    ...(isId(payload.analysisId) ? { analysisId: payload.analysisId } : {}),
    resumeId: payload.resumeId,
    jobResearchTaskId: payload.jobResearchTaskId,
    data: payload.data,
  }
}

function isResumeAnalysisPayload(payload: unknown): payload is ResumeAnalysisData {
  if (!isRecord(payload) || typeof payload.matchScore !== 'number'
    || !isStringArray(payload.existingSkills) || !isStringArray(payload.missingSkills)
    || !Array.isArray(payload.recommendations) || !Array.isArray(payload.optimizationChanges)) return false
  return payload.recommendations.every((item) => isRecord(item)
    && ['HIGH', 'MEDIUM', 'LOW'].includes(String(item.priority))
    && typeof item.issue === 'string' && typeof item.evidence === 'string'
    && typeof item.action === 'string' && typeof item.rewriteExample === 'string')
    && payload.optimizationChanges.every(isResumeOptimizationChange)
}

function isResumeOptimizationChange(value: unknown): boolean {
  if (!isRecord(value) || typeof value.id !== 'string' || !value.id.trim()
    || typeof value.label !== 'string' || !value.label.trim()
    || !['SKILLS', 'EDUCATION', 'WORK_EXPERIENCE', 'PROJECTS'].includes(String(value.section))) return false
  if (value.kind === 'TEXT_REWRITE') {
    return isRecord(value.textRewrite) && Number.isSafeInteger(value.textRewrite.entryIndex)
      && Number(value.textRewrite.entryIndex) >= 0
      && (value.textRewrite.highlightIndex === null
        || (Number.isSafeInteger(value.textRewrite.highlightIndex) && Number(value.textRewrite.highlightIndex) >= 0))
      && typeof value.textRewrite.before === 'string' && value.textRewrite.before.length > 0
      && typeof value.textRewrite.after === 'string' && value.textRewrite.after.length > 0
      && value.skills === null && value.reorder === null
  }
  if (value.kind === 'SKILL_ORGANIZATION') {
    return value.textRewrite === null && isRecord(value.skills)
      && isStringArray(value.skills.before) && isStringArray(value.skills.after) && value.reorder === null
  }
  if (value.kind === 'ENTRY_REORDER') {
    return value.textRewrite === null && value.skills === null && isRecord(value.reorder)
      && isIntegerArray(value.reorder.afterOrder) && isStringArray(value.reorder.beforeLabels)
      && isStringArray(value.reorder.afterLabels) && isStringArray(value.reorder.identityKeys)
  }
  return false
}

function profileReadinessFrom(payload: Record<string, unknown> | null): ProfileReadinessResultPayload | undefined {
  if (payload === null
    || typeof payload.collectingProfile !== 'boolean'
    || !isStringArray(payload.missingProfileFields)
    || typeof payload.offerSaveResume !== 'boolean'
    || typeof payload.offerStartInterview !== 'boolean'
    || (payload.savedResumeId !== undefined && !isId(payload.savedResumeId))
    || (payload.existingResumeId !== undefined && !isId(payload.existingResumeId))
    || (payload.resumeSelectionRequired !== undefined && typeof payload.resumeSelectionRequired !== 'boolean')) {
    return undefined
  }
  const materialIntent = workflowFromWire(payload.materialIntent)
  if (payload.materialIntent !== undefined && payload.materialIntent !== 'NONE' && materialIntent === undefined) {
    return undefined
  }
  return {
    collectingProfile: payload.collectingProfile,
    missingProfileFields: [...payload.missingProfileFields],
    offerSaveResume: payload.offerSaveResume,
    offerStartInterview: payload.offerStartInterview,
    ...(payload.resumeSelectionRequired !== undefined ? { resumeSelectionRequired: payload.resumeSelectionRequired } : {}),
    ...(payload.savedResumeId !== undefined ? { savedResumeId: payload.savedResumeId as number } : {}),
    ...(payload.existingResumeId !== undefined ? { existingResumeId: payload.existingResumeId as number } : {}),
    ...(materialIntent ? { materialIntent } : {}),
  }
}

function workflowFromWire(value: unknown): ConversationWorkflow | undefined {
  if (value === 'RESUME_DIAGNOSIS') return 'RESUME_OPTIMIZATION'
  return ['INTERVIEW', 'RESEARCH', 'RESUME_OPTIMIZATION', 'JOB_MATCH_DIAGNOSIS'].includes(String(value))
    ? value as ConversationWorkflow
    : undefined
}

function isId(value: unknown): value is number {
  return Number.isSafeInteger(value) && Number(value) > 0
}

function normalizeMessage(message: ConversationDetail['messages'][number], index: number): ConversationMessage {
  return {
    id: message.id,
    runId: message.runId,
    role: message.role ?? 'ASSISTANT',
    content: message.content,
    sequence: message.sequence ?? index + 1,
    clientMessageKey: message.clientMessageKey,
  }
}

function mergeMessages(restored: ConversationMessage[], existing: ConversationMessage[]): ConversationMessage[] {
  const merged = [...restored]
  existing
    .filter((message) => message.role === 'USER' && !merged.some((item) => sameMessageIdentity(item, message)))
    .forEach((message) => merged.push(message))
  return merged.map((message, index) => ({ ...message, sequence: message.sequence ?? index + 1 }))
    .sort((left, right) => (left.sequence ?? Number.MAX_SAFE_INTEGER) - (right.sequence ?? Number.MAX_SAFE_INTEGER))
}

function sameMessageIdentity(left: ConversationMessage, right: ConversationMessage): boolean {
  if (left.clientMessageKey !== null && right.clientMessageKey !== null) {
    return left.clientMessageKey === right.clientMessageKey
  }
  if (left.id !== null && right.id !== null) return left.id === right.id
  if (left.sequence !== undefined && right.sequence !== undefined) {
    return left.sequence === right.sequence && left.role === right.role
  }
  return left.runId !== null && right.runId !== null
    && left.runId === right.runId && left.role === right.role
}

function isMarketSummaryPayload(payload: unknown): payload is MarketSummaryResultPayload {
  if (!isRecord(payload)) return false
  return typeof payload.mode === 'string' && payload.mode.trim().length > 0
    && isStringArray(payload.requiredSkills)
    && isStringArray(payload.preferredSkills)
    && isStringArray(payload.marketKeywords)
    && typeof payload.summary === 'string'
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item) => typeof item === 'string')
}

function isIntegerArray(value: unknown): value is number[] {
  return Array.isArray(value) && value.every((item) => Number.isSafeInteger(item) && item >= 0)
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

export const useConversationStore = defineStore('conversation', () => {
  const state = ref<ConversationStreamState>(createConversationStreamState())
  const isLoading = ref(false)
  const isSubmitting = ref(false)
  const retryDraft = ref<ConversationRetryDraft | null>(null)
  const conversationSummaries = ref<ConversationSummary[]>([])
  const conversationSummaryCursor = ref<string | null>(null)
  const conversationSummaryHasMore = ref(true)
  const conversationSummaryLoading = ref(false)
  const conversationSummaryLoadingMore = ref(false)
  const conversationSummaryError = ref('')
  const conversationSummaryAppendError = ref('')
  let activeStream: ReturnType<typeof streamRun> | null = null
  const runCommands = new Map<string, {
    conversationId: number
    message: string
    resumeId?: number | null
    jobDescription?: string
    jobDescriptionName?: string
    jobResearchTaskId?: number | null
  }>()
  const runTaskIds = new Map<string, number | null>()
  let retryCounter = 0
  let streamGeneration = 0
  let loadGeneration = 0
  let summaryGeneration = 0
  let sessionGeneration = 0
  let idempotencyCounter = 0
  let submissionCounter = 0
  let activeSubmissionToken = 0
  const ignoredRunIds = new Set<string>()

  function apply(event: AgentEvent) {
    if (ignoredRunIds.has(event.runId)) return
    state.value = reduceAgentEvent(state.value, event, runTaskIds.get(event.runId))
  }

  async function create(request: CreateConversationRequest): Promise<ConversationSession | null> {
    if (isSubmitting.value) return null
    const generation = sessionGeneration
    const idempotencyKey = request.idempotencyKey ?? newIdempotencyKey()
    const outbound: CreateConversationRequest = {
      message: request.message,
      ...(request.resumeId !== undefined ? { resumeId: request.resumeId } : {}),
      ...(request.jobDescription !== undefined ? { jobDescription: request.jobDescription } : {}),
      ...(request.jobDescriptionName !== undefined ? { jobDescriptionName: request.jobDescriptionName } : {}),
      ...(request.jobResearchTaskId !== undefined ? { jobResearchTaskId: request.jobResearchTaskId } : {}),
      idempotencyKey,
    }
    if (!state.value.messages.some((message) => message.clientMessageKey === idempotencyKey)) {
      appendUserMessage(outbound.message, idempotencyKey)
    }
    const submissionToken = beginSubmission()
    state.value = { ...state.value, error: null, connectionState: 'idle' }
    try {
      const response = await createConversation(outbound)
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session !== null) return null
      const { runId, jobResearchTaskId, messageId, ...session } = response
      state.value = { ...state.value, session }
      bindSubmittedMessage(idempotencyKey, messageId, runId)
      runCommands.set(runId, { conversationId: session.sessionId, ...outbound })
      runTaskIds.set(runId, jobResearchTaskId ?? null)
      startStream(session.sessionId, runId, 0)
      conversationSummaries.value = mergeConversationSummaries([{
        id: session.sessionId,
        title: titleFromMessage(outbound.message),
        status: session.status,
        createdAt: new Date().toISOString(),
      }], conversationSummaries.value)
      retryDraft.value = null
      return session
    } catch (caught) {
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session !== null) return null
      state.value = { ...state.value, error: errorMessage(caught), connectionState: 'retryable' }
      retryDraft.value = { kind: 'create', request: outbound, ownerConversationId: null, ownerGeneration: generation }
      return null
    } finally {
      if (isCurrentSubmission(submissionToken)) isSubmitting.value = false
    }
  }

  async function activateRoute(conversationId: number): Promise<ConversationDetail | null> {
    if (state.value.session?.sessionId === conversationId && activeStream !== null) return null
    return load(conversationId)
  }

  async function load(conversationId: number): Promise<ConversationDetail | null> {
    const generation = ++loadGeneration
    sessionGeneration += 1
    invalidateSubmission()
    retryDraft.value = null
    const existingMessages = state.value.session?.sessionId === conversationId ? state.value.messages : []
    isLoading.value = true
    streamGeneration += 1
    activeStream?.stop()
    activeStream = null
    ignoredRunIds.clear()
    state.value = { ...createConversationStreamState(), connectionState: 'connecting' }
    try {
      const detail = await getConversation(conversationId)
      if (generation !== loadGeneration) return null
      state.value = {
        ...createConversationStreamState(),
        session: detail.session,
        messages: mergeMessages(detail.messages.map(normalizeMessage), existingMessages),
        activities: detail.activities,
        resultCards: detail.resultCards.map(normalizeResultCard),
        connectionState: 'done',
      }
      return detail
    } catch (caught) {
      if (generation !== loadGeneration) return null
      state.value = { ...createConversationStreamState(), error: errorMessage(caught) }
      return null
    } finally {
      if (generation === loadGeneration) isLoading.value = false
    }
  }

  function resetConversation() {
    loadGeneration += 1
    sessionGeneration += 1
    invalidateSubmission()
    streamGeneration += 1
    activeStream?.stop()
    activeStream = null
    ignoredRunIds.clear()
    isLoading.value = false
    retryDraft.value = null
    state.value = createConversationStreamState()
  }

  async function loadConversationSummaries() {
    const generation = ++summaryGeneration
    conversationSummaryLoading.value = true
    conversationSummaryError.value = ''
    conversationSummaryAppendError.value = ''
    try {
      const page = await listConversations(null, 20)
      if (generation === summaryGeneration) {
        conversationSummaries.value = page.items
        conversationSummaryCursor.value = page.nextCursor
        conversationSummaryHasMore.value = page.hasMore
      }
    } catch (caught) {
      if (generation === summaryGeneration) {
        conversationSummaries.value = []
        conversationSummaryCursor.value = null
        conversationSummaryHasMore.value = true
        conversationSummaryError.value = errorMessage(caught)
      }
    } finally {
      if (generation === summaryGeneration) conversationSummaryLoading.value = false
    }
  }

  async function loadMoreConversationSummaries() {
    if (!conversationSummaryHasMore.value || conversationSummaryLoading.value
      || conversationSummaryLoadingMore.value) return
    const generation = summaryGeneration
    conversationSummaryLoadingMore.value = true
    conversationSummaryAppendError.value = ''
    try {
      const page = await listConversations(conversationSummaryCursor.value, 20)
      if (generation === summaryGeneration) {
        conversationSummaries.value = mergeConversationSummaries(conversationSummaries.value, page.items)
        conversationSummaryCursor.value = page.nextCursor
        conversationSummaryHasMore.value = page.hasMore
      }
    } catch (caught) {
      if (generation === summaryGeneration) {
        conversationSummaryAppendError.value = errorMessage(caught)
      }
    } finally {
      if (generation === summaryGeneration) conversationSummaryLoadingMore.value = false
    }
  }

  function resetForAuth() {
    resetConversation()
    summaryGeneration += 1
    conversationSummaries.value = []
    conversationSummaryCursor.value = null
    conversationSummaryHasMore.value = true
    conversationSummaryLoading.value = false
    conversationSummaryLoadingMore.value = false
    conversationSummaryError.value = ''
    conversationSummaryAppendError.value = ''
    runCommands.clear()
    runTaskIds.clear()
  }

  async function send(request: SendConversationMessageRequest): Promise<SendConversationMessageResponse | null> {
    if (isSubmitting.value) return null
    if (state.value.session === null) throw new Error('Conversation session has not been created')
    const conversationId = state.value.session.sessionId
    const generation = sessionGeneration
    const idempotencyKey = request.idempotencyKey ?? newIdempotencyKey()
    const outbound: SendConversationMessageRequest = {
      message: request.message,
      ...(request.resumeId !== undefined ? { resumeId: request.resumeId } : {}),
      ...(request.jobDescription !== undefined ? { jobDescription: request.jobDescription } : {}),
      ...(request.jobDescriptionName !== undefined ? { jobDescriptionName: request.jobDescriptionName } : {}),
      ...(request.jobResearchTaskId !== undefined ? { jobResearchTaskId: request.jobResearchTaskId } : {}),
      idempotencyKey,
    }
    if (!state.value.messages.some((message) => message.clientMessageKey === idempotencyKey)) {
      appendUserMessage(outbound.message, idempotencyKey)
    }
    const submissionToken = beginSubmission()
    state.value = { ...state.value, error: null }
    try {
      const response = await sendMessage(conversationId, outbound)
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== conversationId) return response
      if (request.resumeId !== undefined && request.resumeId !== null) {
        state.value = { ...state.value, session: { ...state.value.session, resumeId: request.resumeId } }
      }
      bindSubmittedMessage(idempotencyKey, response.messageId, response.runId)
      runCommands.set(response.runId, { conversationId, ...outbound })
      runTaskIds.set(response.runId, response.jobResearchTaskId ?? null)
      startStream(conversationId, response.runId, 0)
      retryDraft.value = null
      return response
    } catch (caught) {
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== conversationId) return null
      state.value = { ...state.value, error: errorMessage(caught), connectionState: 'retryable' }
      retryDraft.value = { kind: 'send', request: outbound, ownerConversationId: conversationId, ownerGeneration: generation }
      return null
    } finally {
      if (isCurrentSubmission(submissionToken)) isSubmitting.value = false
    }
  }

  function beginSubmission(): number {
    const token = ++submissionCounter
    activeSubmissionToken = token
    isSubmitting.value = true
    return token
  }

  function invalidateSubmission() {
    activeSubmissionToken = ++submissionCounter
    isSubmitting.value = false
  }

  function isCurrentSubmission(token: number): boolean {
    return activeSubmissionToken === token
  }

  function appendUserMessage(content: string, clientMessageKey: string) {
    state.value = {
      ...state.value,
      messages: [...state.value.messages, { id: Date.now(), runId: `local-user-${Date.now()}`, role: 'USER', content, clientMessageKey }],
    }
  }

  function bindSubmittedMessage(clientMessageKey: string, messageId: number | undefined, runId: string) {
    state.value = {
      ...state.value,
      messages: state.value.messages.map((message) => message.clientMessageKey === clientMessageKey
        ? { ...message, id: messageId ?? message.id, runId }
        : message),
    }
  }

  async function retryLast(): Promise<ConversationSession | SendConversationMessageResponse | null> {
    if (retryDraft.value === null || isSubmitting.value) return null
    const draft = retryDraft.value
    const currentConversationId = state.value.session?.sessionId ?? null
    if (draft.ownerGeneration !== sessionGeneration || draft.ownerConversationId !== currentConversationId) {
      retryDraft.value = null
      return null
    }
    retryDraft.value = null
    return draft.kind === 'create' ? create(draft.request) : send(draft.request)
  }

  function cancelLoad() {
    loadGeneration += 1
    isLoading.value = false
  }

  function newIdempotencyKey(): string {
    idempotencyCounter += 1
    return `message-${Date.now()}-${idempotencyCounter}`
  }

  function startStream(conversationId: number, runId: string, lastSequence: number) {
    const generation = ++streamGeneration
    activeStream?.stop()
    state.value = {
      ...state.value,
      activeRunId: runId,
      connectionState: 'connecting',
      error: null,
      retry: null,
      reconnect: null,
    }
    let stream: ReturnType<typeof streamRun>
    stream = streamRun(conversationId, runId, (event) => {
      if (!isCurrentStream(generation, stream, runId) || event.runId !== runId) return
      apply(event)
    }, { lastSequence })
    activeStream = stream
    void stream.done.then(() => {
      if (!isCurrentStream(generation, stream, runId)) return
      activeStream = null
    }).catch((error: unknown) => {
      if (!isCurrentStream(generation, stream, runId)) return
      if (error instanceof DOMException && error.name === 'AbortError') return
      state.value = {
        ...state.value,
        connectionState: 'retryable',
        error: error instanceof Error ? error.message : 'Conversation stream connection failed',
        reconnect: { runId, lastSequence: state.value.lastSequence[runId] ?? lastSequence },
      }
    })
  }

  function isCurrentStream(generation: number, stream: ReturnType<typeof streamRun>, runId: string): boolean {
    return streamGeneration === generation && activeStream === stream && state.value.activeRunId === runId
  }

  async function retry(): Promise<SendConversationMessageResponse | null> {
    if (isSubmitting.value) return null
    const retryState = state.value.retry
    if (retryState === null) return null
    const command = runCommands.get(retryState.runId)
    if (command === undefined) return null
    const generation = sessionGeneration
    const submissionToken = beginSubmission()
    try {
      const response = await sendMessage(command.conversationId, {
        message: command.message,
        ...(command.resumeId !== undefined ? { resumeId: command.resumeId } : {}),
        ...(command.jobDescription !== undefined ? { jobDescription: command.jobDescription } : {}),
        ...(command.jobDescriptionName !== undefined ? { jobDescriptionName: command.jobDescriptionName } : {}),
        ...(command.jobResearchTaskId !== undefined ? { jobResearchTaskId: command.jobResearchTaskId } : {}),
        idempotencyKey: newRetryIdempotencyKey(),
      })
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== command.conversationId) return response
      runCommands.set(response.runId, { ...command, message: command.message })
      runTaskIds.set(response.runId, response.jobResearchTaskId ?? null)
      startStream(command.conversationId, response.runId, 0)
      return response
    } catch (caught) {
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== command.conversationId) return null
      state.value = { ...state.value, error: errorMessage(caught), connectionState: 'retryable' }
      return null
    } finally {
      if (isCurrentSubmission(submissionToken)) isSubmitting.value = false
    }
  }

  function reconnect() {
    const reconnectState = state.value.reconnect
    if (reconnectState === null || state.value.session === null) return
    startStream(state.value.session.sessionId, reconnectState.runId, reconnectState.lastSequence)
  }

  async function stop(): Promise<void> {
    const conversationId = state.value.session?.sessionId
    const runId = state.value.activeRunId
    if (conversationId === undefined || runId === null) return
    try {
      await cancelRun(conversationId, runId)
    } catch (caught) {
      state.value = { ...state.value, error: errorMessage(caught) }
      return
    }
    ignoredRunIds.add(runId)
    streamGeneration += 1
    activeStream?.stop()
    activeStream = null
    state.value = {
      ...state.value,
      activeRunId: null,
      connectionState: 'idle',
      error: null,
      reconnect: null,
    }
  }

  async function editLatest(messageId: number, content: string): Promise<SendConversationMessageResponse | null> {
    if (isSubmitting.value || state.value.session === null) return null
    const latestUserMessage = [...state.value.messages].reverse().find((message) => message.role === 'USER')
    if (latestUserMessage?.id !== messageId) return null
    const conversationId = state.value.session.sessionId
    const oldRunId = latestUserMessage.runId
    const generation = sessionGeneration
    const submissionToken = beginSubmission()
    const idempotencyKey = newEditIdempotencyKey()
    try {
      const response = await editLatestMessage(conversationId, messageId, { message: content, idempotencyKey })
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== conversationId) return response
      if (oldRunId !== null) ignoredRunIds.add(oldRunId)
      const nextLastSequence = { ...state.value.lastSequence }
      if (oldRunId !== null) delete nextLastSequence[oldRunId]
      state.value = {
        ...state.value,
        messages: state.value.messages
          .filter((message) => message.role !== 'ASSISTANT' || message.runId !== oldRunId)
          .map((message) => message.id === messageId && message.role === 'USER'
            ? { ...message, content, runId: response.runId, clientMessageKey: idempotencyKey }
            : message),
        activities: state.value.activities.filter((activity) => activity.runId !== oldRunId),
        resultCards: state.value.resultCards.filter((card) => card.runId !== oldRunId),
        lastSequence: nextLastSequence,
        error: null,
        retry: null,
        reconnect: null,
      }
      runCommands.delete(oldRunId ?? '')
      runTaskIds.delete(oldRunId ?? '')
      runCommands.set(response.runId, { conversationId, message: content })
      runTaskIds.set(response.runId, response.jobResearchTaskId ?? null)
      startStream(conversationId, response.runId, 0)
      return response
    } catch (caught) {
      if (!isCurrentSubmission(submissionToken)
        || generation !== sessionGeneration
        || state.value.session?.sessionId !== conversationId) return null
      state.value = { ...state.value, error: errorMessage(caught) }
      return null
    } finally {
      if (isCurrentSubmission(submissionToken)) isSubmitting.value = false
    }
  }

  function newRetryIdempotencyKey(): string {
    retryCounter += 1
    return `retry-${Date.now()}-${retryCounter}`
  }

  function newEditIdempotencyKey(): string {
    idempotencyCounter += 1
    return `edit-${Date.now()}-${idempotencyCounter}`
  }

  async function retryFailure(runId: string): Promise<SendConversationMessageResponse | null> {
    if (isSubmitting.value || state.value.session === null) return null
    const command = runCommands.get(runId)
    if (command) {
      return send({
        message: command.message,
        ...(command.resumeId !== undefined ? { resumeId: command.resumeId } : {}),
        ...(command.jobDescription !== undefined ? { jobDescription: command.jobDescription } : {}),
        ...(command.jobDescriptionName !== undefined ? { jobDescriptionName: command.jobDescriptionName } : {}),
        ...(command.jobResearchTaskId !== undefined ? { jobResearchTaskId: command.jobResearchTaskId } : {}),
      })
    }
    const original = state.value.messages.find((message) => message.role === 'USER' && message.runId === runId)
    if (!original) return null
    return send({ message: original.content })
  }

  function markResumeSaved(resumeId: number) {
    if (state.value.session) {
      state.value = { ...state.value, session: { ...state.value.session, resumeId } }
    }
  }

  function mergeConversationSummaries(current: ConversationSummary[], incoming: ConversationSummary[]) {
    const seen = new Set<number>()
    return [...current, ...incoming].filter((item) => {
      if (seen.has(item.id)) return false
      seen.add(item.id)
      return true
    })
  }

  function titleFromMessage(message: string) {
    const normalized = message.trim().replace(/\s+/g, ' ')
    if (!normalized) return '新对话'
    return normalized.length <= 28 ? normalized : `${normalized.slice(0, 28)}…`
  }

  return {
    state,
    session: computed(() => state.value.session),
    messages: computed(() => state.value.messages),
    activities: computed(() => state.value.activities),
    resultCards: computed(() => state.value.resultCards),
    activeRunId: computed(() => state.value.activeRunId),
    lastSequence: computed(() => state.value.lastSequence),
    connectionState: computed(() => state.value.connectionState),
    isLoading,
    isSubmitting,
    retryDraft,
    conversationSummaries,
    conversationSummaryHasMore,
    conversationSummaryLoading,
    conversationSummaryLoadingMore,
    conversationSummaryError,
    conversationSummaryAppendError,
    error: computed(() => state.value.error),
    retryState: computed(() => state.value.retry),
    reconnectState: computed(() => state.value.reconnect),
    create,
    loadConversationSummaries,
    loadMoreConversationSummaries,
    activateRoute,
    load,
    cancelLoad,
    resetConversation,
    resetForAuth,
    retryLast,
    send,
    retry,
    retryFailure,
    reconnect,
    stop,
    editLatest,
    markResumeSaved,
  }
})
