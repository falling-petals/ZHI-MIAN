import { http, unwrap } from './http'
import type { CreateInterviewRequest, InterviewSession, InterviewSubmission, InterviewSummary, InterviewTranscription } from '../types/api'

export function createInterview(request: CreateInterviewRequest) {
  return unwrap<InterviewSession>(http.post(
    '/interviews',
    request,
    { timeout: 120_000 },
  ))
}

export function listInterviews() {
  return unwrap<InterviewSummary[]>(http.get('/interviews'))
}

export function getInterview(id: string | number) {
  return unwrap<InterviewSession>(http.get(`/interviews/${id}`))
}

export function submitInterviewAnswer(id: string | number, answer: string) {
  return unwrap<InterviewSubmission>(http.post(
    `/interviews/${id}/answers`,
    { answer },
    { timeout: 120_000 },
  ))
}

export function finishInterview(id: string | number) {
  return unwrap<InterviewSession>(http.post(`/interviews/${id}/finish`, undefined, { timeout: 120_000 }))
}

export function transcribeInterviewAudio(id: string | number, wav: Blob) {
  const data = new FormData()
  data.set('file', wav, 'interview-answer.wav')
  return unwrap<InterviewTranscription>(http.post(
    `/interviews/${id}/transcriptions`,
    data,
    { timeout: 240_000 },
  ))
}
