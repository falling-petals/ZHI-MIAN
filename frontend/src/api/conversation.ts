import { http, unwrap } from './http'
import type {
  AgentEvent,
  ConversationDetail,
  ConversationPage,
  ConversationSummary,
  CreateConversationRequest,
  CreateConversationResponse,
  EditConversationMessageRequest,
  SendConversationMessageRequest,
  SendConversationMessageResponse,
  Resume,
} from '../types/api'

const STREAM_RECONNECT_ATTEMPTS = 2
const STREAM_RECONNECT_DELAY_MS = 250
const AGENT_EVENT_TYPES = ['MESSAGE_DELTA', 'AGENT_STATUS', 'TOOL_STARTED', 'TOOL_FINISHED', 'RESULT_CARD', 'ERROR', 'DONE'] as const
const AGENT_EVENT_STATUSES = ['RUNNING', 'SUCCEEDED', 'FAILED', 'DONE'] as const

export interface StreamRunOptions {
  lastSequence?: number
  maxReconnectAttempts?: number
  reconnectDelayMs?: number
}

export interface ConversationStream {
  done: Promise<void>
  stop: () => void
}

class StreamProtocolError extends Error {}
class StreamHttpError extends Error {}

export function createConversation(request: CreateConversationRequest) {
  return unwrap<CreateConversationResponse>(http.post('/conversations', request))
}

export function getConversation(conversationId: number) {
  return unwrap<ConversationDetail>(http.get(`/conversations/${conversationId}`))
}

export function listConversations(cursor?: string | null, limit = 20) {
  return unwrap<ConversationPage>(http.get('/conversations', {
    params: { limit, ...(cursor ? { cursor } : {}) },
  }))
}

export function sendMessage(conversationId: number, request: SendConversationMessageRequest) {
  return unwrap<SendConversationMessageResponse>(http.post(`/conversations/${conversationId}/messages`, request))
}

export function cancelRun(conversationId: number, runId: string) {
  return unwrap<void>(http.post(`/conversations/${conversationId}/runs/${encodeURIComponent(runId)}/cancel`))
}

export function editLatestMessage(conversationId: number, messageId: number, request: EditConversationMessageRequest) {
  return unwrap<SendConversationMessageResponse>(http.patch(
    `/conversations/${conversationId}/messages/${messageId}`,
    request,
  ))
}

export function saveTemporaryProfile(conversationId: number, title?: string, mode: 'NEW_VERSION' | 'OVERWRITE' = 'NEW_VERSION', resumeId?: number | null) {
  return unwrap<Resume>(http.post(`/conversations/${conversationId}/temporary-profile/save`, { title, mode, resumeId }))
}

export function discardTemporaryProfile(conversationId: number) {
  return unwrap<void>(http.delete(`/conversations/${conversationId}/temporary-profile`))
}

/** Parse one server-sent event frame; comments and blank frames are keep-alives. */
export function parseAgentEventFrame(frame: string): AgentEvent | null {
  let eventName: string | null = null
  let eventId: number | null = null
  const dataLines: string[] = []

  for (const line of frame.split(/\r?\n/)) {
    if (line.startsWith(':') || line.length === 0) continue
    const separator = line.indexOf(':')
    const field = separator < 0 ? line : line.slice(0, separator)
    const value = separator < 0 ? '' : line.slice(separator + 1).trimStart()
    if (field === 'event') eventName = value
    if (field === 'id') eventId = parseEventId(value)
    if (field === 'data') dataLines.push(value)
  }

  if (dataLines.length === 0) return null

  const data = dataLines.join('\n').trim()
  if (!data) return null

  try {
    const event = parseAgentEvent(JSON.parse(data))
    if ((eventId !== null && event.sequence !== eventId)
      || (eventName !== null && event.type !== eventName)) {
      throw new StreamProtocolError('AI event format is invalid')
    }
    return event
  } catch (cause) {
    if (cause instanceof StreamProtocolError) throw cause
    throw new StreamProtocolError('AI event format is invalid', { cause })
  }
}

function parseAgentEvent(value: unknown): AgentEvent {
  if (!isRecord(value)
    || typeof value.runId !== 'string' || value.runId.trim().length === 0
    || !isSequence(value.sequence)
    || !isEventType(value.type)
    || !isEventStatus(value.status)
    || typeof value.timestamp !== 'string' || value.timestamp.trim().length === 0 || Number.isNaN(Date.parse(value.timestamp))
    || !isNullableString(value.stage)
    || !isNullableString(value.title)
    || !isNullableString(value.summary)
    || !isNullableString(value.tool)
    || !isPayload(value.payload)) {
    throw new StreamProtocolError('AI event format is invalid')
  }
  return {
    runId: value.runId,
    sequence: value.sequence,
    type: value.type,
    stage: value.stage,
    title: value.title,
    summary: value.summary,
    tool: value.tool,
    status: value.status,
    payload: value.payload,
    timestamp: value.timestamp,
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isSequence(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function isEventType(value: unknown): value is AgentEvent['type'] {
  return typeof value === 'string' && (AGENT_EVENT_TYPES as readonly string[]).includes(value)
}

function isEventStatus(value: unknown): value is AgentEvent['status'] {
  return typeof value === 'string' && (AGENT_EVENT_STATUSES as readonly string[]).includes(value)
}

function isNullableString(value: unknown): value is string | null {
  return value === null || typeof value === 'string'
}

function isPayload(value: unknown): value is Record<string, unknown> | null {
  return value === null || (isRecord(value) && !Array.isArray(value))
}

function parseEventId(value: string): number {
  if (!/^\d+$/.test(value)) throw new StreamProtocolError('AI event format is invalid')
  const id = Number(value)
  if (!Number.isSafeInteger(id)) throw new StreamProtocolError('AI event format is invalid')
  return id
}

export function streamRun(
  conversationId: number,
  runId: string,
  onEvent: (event: AgentEvent) => void,
  options: StreamRunOptions = {},
): ConversationStream {
  const controller = new AbortController()
  let lastSequence = options.lastSequence ?? 0
  let completed = false
  const maxReconnectAttempts = options.maxReconnectAttempts ?? STREAM_RECONNECT_ATTEMPTS
  const reconnectDelayMs = options.reconnectDelayMs ?? STREAM_RECONNECT_DELAY_MS

  const done = (async () => {
    for (let attempt = 0; !completed && !controller.signal.aborted; attempt += 1) {
      try {
        const response = await fetch(streamUrl(conversationId, runId), {
          headers: streamHeaders(lastSequence),
          signal: controller.signal,
        })
        if (!response.ok) {
          throw new StreamHttpError(`Conversation stream request failed (HTTP ${response.status})`)
        }
        if (response.body === null) {
          throw new StreamProtocolError('Conversation stream response is empty')
        }
        await readEvents(response.body, (event) => {
          if (event.runId !== runId || event.sequence <= lastSequence) return
          onEvent(event)
          lastSequence = event.sequence
          completed = event.type === 'DONE'
        })
      } catch (error) {
        if (controller.signal.aborted) return
        if (error instanceof StreamProtocolError || error instanceof StreamHttpError) throw error
        if (attempt >= maxReconnectAttempts) {
          throw new Error('Conversation stream connection was interrupted', { cause: error })
        }
        await waitForReconnect(controller.signal, reconnectDelayMs)
        continue
      }

      if (!completed && !controller.signal.aborted) {
        if (attempt >= maxReconnectAttempts) throw new Error('Conversation stream connection was interrupted')
        await waitForReconnect(controller.signal, reconnectDelayMs)
      }
    }
  })()

  return { done, stop: () => controller.abort() }
}

function streamUrl(conversationId: number, runId: string): string {
  const baseUrl = import.meta.env.VITE_API_BASE_URL ?? '/api'
  return `${baseUrl.replace(/\/$/, '')}/conversations/${conversationId}/runs/${encodeURIComponent(runId)}/events`
}

function streamHeaders(lastSequence: number): HeadersInit {
  const headers: Record<string, string> = { Accept: 'text/event-stream' }
  const token = localStorage.getItem('zhimian.token')
  if (token) headers.Authorization = `Bearer ${token}`
  if (lastSequence > 0) headers['Last-Event-ID'] = String(lastSequence)
  return headers
}

async function readEvents(body: ReadableStream<Uint8Array>, onEvent: (event: AgentEvent) => void): Promise<void> {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffered = ''
  try {
    while (true) {
      const { done, value } = await reader.read()
      buffered += decoder.decode(value, { stream: true })
      if (done) buffered += decoder.decode()
      const frames = takeCompleteFrames(buffered)
      buffered = frames.remainder
      frames.values.forEach((frame) => {
        const event = parseAgentEventFrame(frame)
        if (event !== null) onEvent(event)
      })
      if (done) {
        return
      }
    }
  } finally {
    reader.releaseLock()
  }
}

function takeCompleteFrames(value: string): { values: string[]; remainder: string } {
  const values: string[] = []
  let remainder = value
  const separator = /\r?\n\r?\n/
  let match = separator.exec(remainder)
  while (match?.index !== undefined) {
    values.push(remainder.slice(0, match.index))
    remainder = remainder.slice(match.index + match[0].length)
    match = separator.exec(remainder)
  }
  return { values, remainder }
}

function waitForReconnect(signal: AbortSignal, delayMs: number): Promise<void> {
  return new Promise((resolve) => {
    const abort = () => {
      window.clearTimeout(timer)
      resolve()
    }
    const timer = window.setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve()
    }, delayMs)
    signal.addEventListener('abort', abort, { once: true })
  })
}
