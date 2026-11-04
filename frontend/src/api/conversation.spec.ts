import { afterEach, describe, expect, it, vi } from 'vitest'
import { parseAgentEventFrame, streamRun } from './conversation'

function eventJson(overrides: Record<string, unknown> = {}): string {
  return JSON.stringify({
    runId: 'run-1',
    sequence: 1,
    type: 'DONE',
    stage: null,
    title: null,
    summary: null,
    tool: null,
    status: 'DONE',
    payload: null,
    timestamp: '2026-07-21T00:00:00Z',
    ...overrides,
  })
}

describe('conversation SSE parser', () => {
  afterEach(() => {
    localStorage.clear()
    vi.unstubAllGlobals()
  })

  it('parses event, id, and multi-line data fields', () => {
    const payload = eventJson({
      sequence: 8,
      type: 'TOOL_FINISHED',
      status: 'SUCCEEDED',
      payload: { mode: 'demo' },
    })
    const event = parseAgentEventFrame(`id: 8\nevent: TOOL_FINISHED\ndata: ${payload.slice(0, 30)}\ndata: ${payload.slice(30)}\n\n`)

    expect(event).toMatchObject({ runId: 'run-1', sequence: 8, type: 'TOOL_FINISHED', status: 'SUCCEEDED' })
  })

  it('ignores comments and blank keep-alive frames', () => {
    expect(parseAgentEventFrame(': keep-alive\n\n')).toBeNull()
    expect(parseAgentEventFrame('\n\n')).toBeNull()
  })

  it('rejects malformed, inconsistent, and invalid DTO frames with one stable error', () => {
    const invalidFrames = [
      'data: {not-json}\n\n',
      `id: two\ndata: ${eventJson({ sequence: 2 })}\n\n`,
      `id: 2\nevent: ERROR\ndata: ${eventJson({ sequence: 2, type: 'DONE' })}\n\n`,
      'data: []\n\n',
      `data: ${eventJson({ runId: '', sequence: 1 })}\n\n`,
      `data: ${eventJson({ sequence: -1 })}\n\n`,
      `data: ${eventJson({ type: 'UNKNOWN' })}\n\n`,
      `data: ${eventJson({ status: 'UNKNOWN' })}\n\n`,
      `data: ${eventJson({ timestamp: 'not-a-date' })}\n\n`,
      `data: ${eventJson({ payload: [] })}\n\n`,
    ]

    invalidFrames.forEach((frame) => {
      expect(() => parseAgentEventFrame(frame)).toThrow('AI event format is invalid')
    })
  })

  it('uses fetch with event-stream, bearer token, and Last-Event-ID', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      `id: 3\nevent: DONE\ndata: ${eventJson({ sequence: 3 })}\n\n`,
      { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
    ))
    vi.stubGlobal('fetch', fetchMock)
    localStorage.setItem('zhimian.token', 'token-1')
    const received: string[] = []

    await streamRun(7, 'run-1', (event) => received.push(event.type), { lastSequence: 2 }).done

    expect(fetchMock).toHaveBeenCalledWith('/api/conversations/7/runs/run-1/events', expect.objectContaining({
      headers: expect.objectContaining({
        Accept: 'text/event-stream', Authorization: 'Bearer token-1', 'Last-Event-ID': '2',
      }),
    }))
    expect(received).toEqual(['DONE'])
  })

  it('reconnects after an incomplete response using the last received sequence', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(`id: 2\nevent: MESSAGE_DELTA\ndata: ${eventJson({ sequence: 2, type: 'MESSAGE_DELTA', status: 'RUNNING' })}\n\n`))
      .mockResolvedValueOnce(new Response(`id: 3\nevent: DONE\ndata: ${eventJson({ sequence: 3 })}\n\n`))
    vi.stubGlobal('fetch', fetchMock)

    await streamRun(7, 'run-1', () => undefined, { reconnectDelayMs: 0 }).done

    expect(fetchMock.mock.calls[1][1]).toMatchObject({ headers: expect.objectContaining({ 'Last-Event-ID': '2' }) })
  })

  it('reconnects a rejected fetch using the supplied Last-Event-ID', async () => {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(new Response(`id: 5\r\nevent: DONE\r\ndata: ${eventJson({ sequence: 5 })}\r\n\r\n`))
    vi.stubGlobal('fetch', fetchMock)

    await streamRun(7, 'run-1', () => undefined, { lastSequence: 4, reconnectDelayMs: 0 }).done

    expect(fetchMock.mock.calls[1][1]).toMatchObject({ headers: expect.objectContaining({ 'Last-Event-ID': '4' }) })
  })

  it('does not advance Last-Event-ID when the event consumer throws', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(`id: 2\nevent: MESSAGE_DELTA\ndata: ${eventJson({ sequence: 2, type: 'MESSAGE_DELTA', status: 'RUNNING' })}\n\n`))
      .mockResolvedValueOnce(new Response(`id: 3\nevent: DONE\ndata: ${eventJson({ sequence: 3 })}\n\n`))
    vi.stubGlobal('fetch', fetchMock)
    let calls = 0

    await streamRun(7, 'run-1', () => {
      calls += 1
      if (calls === 1) throw new Error('render failed')
    }, {
      lastSequence: 1,
      reconnectDelayMs: 0,
    }).done

    expect(fetchMock.mock.calls[1][1]).toMatchObject({ headers: expect.objectContaining({ 'Last-Event-ID': '1' }) })
  })

  it('does not dispatch an unterminated EOF frame and reconnects', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(`id: 2\nevent: DONE\ndata: ${eventJson({ sequence: 2 })}`))
      .mockResolvedValueOnce(new Response(`id: 3\nevent: DONE\ndata: ${eventJson({ sequence: 3 })}\n\n`))
    vi.stubGlobal('fetch', fetchMock)
    const received: number[] = []

    await streamRun(7, 'run-1', (event) => received.push(event.sequence), { reconnectDelayMs: 0 }).done

    expect(received).toEqual([3])
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('fails with a stable error after exhausting reconnect attempts', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('network')))

    await expect(streamRun(7, 'run-1', () => undefined, {
      maxReconnectAttempts: 1, reconnectDelayMs: 0,
    }).done).rejects.toThrow('Conversation stream connection was interrupted')
  })

  it('rejects a non-success stream response without reconnecting', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('', { status: 503 }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(streamRun(7, 'run-1', () => undefined).done)
      .rejects.toThrow('Conversation stream request failed (HTTP 503)')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('does not reconnect after stop aborts an in-flight stream', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      `id: 1\nevent: MESSAGE_DELTA\ndata: ${eventJson({ sequence: 1, type: 'MESSAGE_DELTA', status: 'RUNNING' })}\n\n`,
    ))
    vi.stubGlobal('fetch', fetchMock)

    const stream = streamRun(7, 'run-1', () => undefined, { reconnectDelayMs: 0 })
    stream.stop()
    await stream.done

    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('parses a CRLF event split across ReadableStream chunks', async () => {
    const encoder = new TextEncoder()
    const payload = eventJson({ sequence: 3 })
    const body = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode('id: 3\r\nevent: DO'))
        controller.enqueue(encoder.encode(`NE\r\ndata: ${payload.slice(0, 30)}`))
        controller.enqueue(encoder.encode(`\r\ndata: ${payload.slice(30)}\r\n\r\n`))
        controller.close()
      },
    })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(body, { status: 200 })))
    const received: string[] = []

    await streamRun(7, 'run-1', (event) => received.push(event.type)).done

    expect(received).toEqual(['DONE'])
  })
})
