export interface ApiResponse<T> {
  code: string
  message: string
  data: T
}

export type AgentEventType =
  | 'MESSAGE_DELTA'
  | 'AGENT_STATUS'
  | 'TOOL_STARTED'
  | 'TOOL_FINISHED'
  | 'RESULT_CARD'
  | 'ERROR'
  | 'DONE'

export type AgentEventStatus = 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'DONE'

export interface AgentEvent {
  runId: string
  sequence: number
  type: AgentEventType
  stage: string | null
  title: string | null
  summary: string | null
  tool: string | null
  status: AgentEventStatus
  payload: Record<string, unknown> | null
  timestamp: string
}

export interface TemporaryProfile {
  targetRole: string | null
  city: string | null
  goal: string | null
  resumeId: number | null
}

export interface ConversationSession {
  sessionId: number
  status: string
  targetRole: string | null
  city: string | null
  resumeId: number | null
}

export interface ConversationSummary {
  id: number
  title: string
  status: string
  createdAt: string
}

export interface ConversationPage {
  items: ConversationSummary[]
  nextCursor: string | null
  hasMore: boolean
}

export interface ConversationMessageSnapshot {
  id: number | null
  runId: string | null
  role?: 'USER' | 'ASSISTANT'
  sequence?: number
  clientMessageKey: string | null
  content: string
}

export interface ConversationActivitySnapshot {
  runId: string
  tool: string | null
  title: string | null
  summary: string | null
  status: 'running' | 'succeeded'
}

export interface CreateConversationRequest {
  message: string
  resumeId?: number | null
  jobDescription?: string
  jobDescriptionName?: string
  jobResearchTaskId?: number | null
  idempotencyKey?: string
}

export interface CreateConversationResponse extends ConversationSession {
  runId: string
  jobResearchTaskId: number | null
  messageId: number
}

export interface SendConversationMessageRequest {
  message: string
  resumeId?: number | null
  jobDescription?: string
  jobDescriptionName?: string
  jobResearchTaskId?: number | null
  idempotencyKey?: string
}

export interface SendConversationMessageResponse {
  runId: string
  jobResearchTaskId: number | null
  messageId: number
}

export interface EditConversationMessageRequest {
  message: string
  idempotencyKey: string
}

export interface MarketSummaryResultPayload {
  mode: string
  requiredSkills: string[]
  preferredSkills: string[]
  marketKeywords: string[]
  summary: string
  jobResearchTaskId?: number | null
}

export interface ProfileReadinessResultPayload {
  collectingProfile: boolean
  missingProfileFields: string[]
  offerSaveResume: boolean
  offerStartInterview: boolean
  resumeSelectionRequired?: boolean
  materialIntent?: ConversationWorkflow
  savedResumeId?: number
  existingResumeId?: number
}

export type ConversationWorkflow =
  | 'INTERVIEW'
  | 'RESEARCH'
  | 'RESUME_OPTIMIZATION'
  | 'JOB_MATCH_DIAGNOSIS'

export type ConversationAttachment =
  | { kind: 'RESUME'; name: string; resumeId: number }
  | { kind: 'JOB_DESCRIPTION'; name: string; text: string }

export interface ParsedMaterial {
  name: string
  kind: 'JOB_DESCRIPTION'
  text: string
}

export interface ResultCard {
  runId: string
  sequence: number
  stage: string | null
  title: string | null
  summary: string | null
  payload: Record<string, unknown> | null
  jobResearchTaskId?: number | null
  marketSummary?: MarketSummaryResultPayload
  profileReadiness?: ProfileReadinessResultPayload
  conversationAnalysis?: ConversationAnalysisResultPayload
  resumeAnalysis?: ResumeAnalysisData
}

export interface ConversationDetail {
  session: ConversationSession
  messages: ConversationMessageSnapshot[]
  activities: ConversationActivitySnapshot[]
  resultCards: ResultCard[]
}

export interface AuthResult {
  token: string
  username: string
}

export interface Resume {
  id: number
  title: string
  versionNo: number
  rawText: string
  targetRole?: string
  targetCity?: string
  structuredData?: ResumeStructuredData | null
}

export interface ResumeStructuredData {
  contact?: {
    name?: string | null
    city?: string | null
    phone?: string | null
    email?: string | null
  } | null
  targetRole?: string | null
  targetIndustry?: string | null
  expectedSalary?: string | null
  skills: string[]
  education: Array<{ school?: string | null; degree?: string | null; major?: string | null; period?: string | null }>
  workExperience: Array<{ organization?: string | null; role?: string | null; period?: string | null; description?: string | null; highlights: string[] }>
  projects: Array<{ name?: string | null; period?: string | null; role?: string | null; background?: string | null; technologyStack?: string | null; result?: string | null; description?: string | null; highlights: string[] }>
  honors: string[]
}

export interface ResumeParseResult {
  rawText: string
  structuredData?: ResumeStructuredData | null
}

export type ResearchStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'INSUFFICIENT_SAMPLES'

export interface JobResearch {
  id: number
  role: string
  city: string
  keywords: string
  status: ResearchStatus
  sampleCount: number
  failureReason?: string
}

export interface JobResearchLog {
  id: number
  stepName: string
  inputSummary?: string
  outputSummary?: string
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED'
  createdAt: string
}

export interface JobPosting {
  id: number
  title: string
  company?: string
  sourceName: string
  sourceUrl: string
}

export interface MarketSummary {
  requiredSkills: string[]
  preferredSkills: string[]
  marketKeywords: string[]
  summary: string
}

export interface JobResearchResult {
  postings: JobPosting[]
  summary: MarketSummary
}

export interface ResumeRecommendation {
  priority: 'HIGH' | 'MEDIUM' | 'LOW'
  issue: string
  evidence: string
  action: string
  rewriteExample: string
}

export interface ResumeAnalysisData {
  matchScore: number
  existingSkills: string[]
  missingSkills: string[]
  recommendations: ResumeRecommendation[]
  optimizationChanges: ResumeOptimizationChange[]
}

export type ResumeOptimizationSection = 'SKILLS' | 'EDUCATION' | 'WORK_EXPERIENCE' | 'PROJECTS'
export type ResumeOptimizationField =
  | 'PROJECT_BACKGROUND' | 'PROJECT_DESCRIPTION' | 'PROJECT_RESULT' | 'PROJECT_HIGHLIGHT'
  | 'WORK_DESCRIPTION' | 'WORK_HIGHLIGHT' | 'SKILLS'
  | 'EDUCATION_ORDER' | 'WORK_ORDER' | 'PROJECT_ORDER'

interface ResumeOptimizationChangeBase {
  id: string
  section: ResumeOptimizationSection
  field: ResumeOptimizationField
  label: string
}

export interface TextRewriteOptimizationChange extends ResumeOptimizationChangeBase {
  kind: 'TEXT_REWRITE'
  textRewrite: { entryIndex: number; highlightIndex: number | null; before: string; after: string }
  skills: null
  reorder: null
}

export interface SkillsOptimizationChange extends ResumeOptimizationChangeBase {
  kind: 'SKILL_ORGANIZATION'
  textRewrite: null
  skills: { before: string[]; after: string[] }
  reorder: null
}

export interface ReorderOptimizationChange extends ResumeOptimizationChangeBase {
  kind: 'ENTRY_REORDER'
  textRewrite: null
  skills: null
  reorder: { afterOrder: number[]; beforeLabels: string[]; afterLabels: string[]; identityKeys: string[] }
}

export type ResumeOptimizationChange =
  | TextRewriteOptimizationChange
  | SkillsOptimizationChange
  | ReorderOptimizationChange

export interface ConversationAnalysisResultPayload {
  analysisId?: number
  mode: 'RESUME_OPTIMIZATION' | 'JOB_MATCH_DIAGNOSIS'
  resumeId: number
  jobResearchTaskId: number | null
  data: ResumeAnalysisData
}

export interface ResumeAnalysisResult {
  id: number
  resumeId: number
  jobResearchTaskId: number | null
  data: ResumeAnalysisData
}

export interface TurnEvaluation {
  score: number
  strengths: string[]
  improvements: string[]
  feedback?: string
  followUp: boolean
}

export interface InterviewTurn {
  id: number
  turnNo: number
  question: string
  answer?: string
  followUp: boolean
  evaluation?: TurnEvaluation
}

export interface InterviewReport {
  overallScore: number
  strengths: string[]
  improvements: string[]
  recommendations: string[]
}

export interface InterviewSession {
  id: number
  resumeId: number | null
  conversationId: number | null
  jobResearchTaskId: number | null
  targetRole?: string | null
  status: 'IN_PROGRESS' | 'COMPLETED'
  report?: InterviewReport
  turns: InterviewTurn[]
}

export interface CreateInterviewRequest {
  conversationId: number
  resumeId?: number | null
  jobResearchTaskId?: number | null
}

export interface InterviewSummary {
  id: number
  targetRole: string
  status: 'IN_PROGRESS' | 'COMPLETED'
  answeredCount: number
  createdAt: string
  completedAt: string | null
}

export interface InterviewSubmission {
  evaluatedTurn: InterviewTurn
  nextTurn?: InterviewTurn
}

export interface InterviewTranscription {
  text: string
}
