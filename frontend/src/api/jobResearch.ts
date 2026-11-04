import { http, unwrap } from './http'
import type { JobResearch, JobResearchLog, JobResearchResult } from '../types/api'

export function createJobResearch(input: Pick<JobResearch, 'role' | 'city' | 'keywords'>) {
  return unwrap<JobResearch>(http.post('/job-researches', input))
}

export function getJobResearch(id: string | number) {
  return unwrap<JobResearch>(http.get(`/job-researches/${id}`))
}

export function listCompletedJobResearches() {
  return unwrap<JobResearch[]>(http.get('/job-researches'))
}

export function getJobResearchLogs(id: string | number) {
  return unwrap<JobResearchLog[]>(http.get(`/job-researches/${id}/logs`))
}

export function getJobResearchResult(id: string | number) {
  return unwrap<JobResearchResult>(http.get(`/job-researches/${id}/result`))
}
