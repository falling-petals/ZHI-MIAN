import { http, unwrap } from './http'
import type { ParsedMaterial, Resume, ResumeParseResult, ResumeStructuredData } from '../types/api'

export type ResumeInput = Pick<Resume, 'title' | 'rawText' | 'targetRole' | 'targetCity'> & {
  structuredData?: ResumeStructuredData | null
}

export function listResumes() {
  return unwrap<Resume[]>(http.get('/resumes'))
}

export function getResume(id: string | number) {
  return unwrap<Resume>(http.get(`/resumes/${id}`))
}

export function createResume(input: ResumeInput) {
  return unwrap<Resume>(http.post('/resumes', input))
}

export function updateResume(id: number, input: ResumeInput) {
  return unwrap<Resume>(http.put(`/resumes/${id}`, input))
}

export function deleteResume(id: number) {
  return unwrap<void>(http.delete(`/resumes/${id}`))
}

export function uploadResume(file: File, fields: Pick<Resume, 'title' | 'targetRole' | 'targetCity'>) {
  const data = new FormData()
  data.set('file', file)
  data.set('title', fields.title)
  if (fields.targetRole) data.set('targetRole', fields.targetRole)
  if (fields.targetCity) data.set('targetCity', fields.targetCity)
  return unwrap<Resume>(http.post('/resumes/upload', data))
}

export function parseResumeFile(file: File) {
  const data = new FormData()
  data.set('file', file)
  return unwrap<ResumeParseResult>(http.post('/resumes/parse', data))
}

export interface PolishInput {
  fieldType: 'PROJECT_DESCRIPTION' | 'PROJECT_BACKGROUND' | 'PROJECT_RESULT' | 'WORK_DESCRIPTION' | 'HIGHLIGHT'
  text: string
  context?: { targetRole?: string; skills?: string[] }
}

export function polishText(input: PolishInput) {
  return unwrap<{ polishedText: string }>(http.post('/resumes/polish', input))
}

export function parseJobDescription(file: File) {
  const data = new FormData()
  data.set('file', file)
  return unwrap<ParsedMaterial>(http.post('/materials/job-description', data))
}
