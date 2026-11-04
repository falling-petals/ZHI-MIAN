import { http, unwrap } from './http'
import type { Resume, ResumeAnalysisResult } from '../types/api'

export function createResumeAnalysis(resumeId: number, _legacyTaskId?: number) {
  return unwrap<ResumeAnalysisResult>(http.post(
    '/resume-analyses',
    { resumeId },
    { timeout: 120_000 },
  ))
}

export function saveResumeOptimization(
  analysisId: number,
  request: { mode: 'OVERWRITE' | 'NEW_VERSION'; selectedChangeIds: string[] },
) {
  return unwrap<Resume>(http.post(`/resume-analyses/${analysisId}/save`, request))
}
