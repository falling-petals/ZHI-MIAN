<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { AlertTriangle, RefreshCw, Wifi } from 'lucide-vue-next'
import AgentProgressCard from '../components/AgentProgressCard.vue'
import ChatComposer from '../components/ChatComposer.vue'
import ConversationHero from '../components/ConversationHero.vue'
import ConversationMessageItem from '../components/ConversationMessageItem.vue'
import ConversationMaterialPicker from '../components/ConversationMaterialPicker.vue'
import ConversationResultCard, { type MarketResultCard } from '../components/ConversationResultCard.vue'
import ConversationFailureCard from '../components/ConversationFailureCard.vue'
import ConversationResumeAnalysisCard from '../components/ConversationResumeAnalysisCard.vue'
import ProfileActionCard from '../components/ProfileActionCard.vue'
import { saveTemporaryProfile } from '../api/conversation'
import { saveResumeOptimization } from '../api/analysis'
import { errorMessage } from '../api/http'
import { createInterview } from '../api/interview'
import { useConversationStore, type ConversationMessage } from '../stores/conversation'
import type { ConversationAttachment, ConversationWorkflow, ProfileReadinessResultPayload, ResultCard } from '../types/api'

const router = useRouter()
const route = useRoute()
const conversation = useConversationStore()
let viewGeneration = 0
let viewActive = true
const isStreaming = computed(() => conversation.connectionState === 'connecting' || conversation.connectionState === 'streaming')
const isEmpty = computed(() => !route.params.id && !conversation.session && !conversation.messages.length
  && !conversation.resultCards.length && !conversation.activities.length)
const hasRetry = computed(() => conversation.retryState !== null)
const hasReconnect = computed(() => conversation.reconnectState !== null)
const hasDraftRetry = computed(() => conversation.retryDraft !== null)
const marketResultCards = computed(() => conversation.resultCards.filter(isMarketResultCard))
const marketCardsByRunId = computed(() => new Map(marketResultCards.value.map((card) => [card.runId, card])))
const failureCardsByRunId = computed(() => new Map(conversation.resultCards
  .filter((card) => card.stage === 'run-failure').map((card) => [card.runId, card])))
const analysisCardsByRunId = computed(() => new Map(conversation.resultCards
  .filter((card) => card.conversationAnalysis !== undefined).map((card) => [card.runId, card])))
const latestUserRunId = computed(() => [...conversation.messages].reverse()
  .find((message) => message.role === 'USER')?.runId ?? null)
const latestProfileResultCard = computed(() => {
  if (isStreaming.value || !latestUserRunId.value) return null
  const profileCards = conversation.resultCards.filter(isProfileResultCard)
  return [...profileCards].reverse()
    .find((card) => card.runId === latestUserRunId.value) ?? null
})
const unknownResultCards = computed(() => conversation.resultCards.filter((card) => !isMarketResultCard(card)
  && card.stage !== 'profile-readiness' && card.stage !== 'run-failure'
  && card.conversationAnalysis === undefined))
const activeActivities = computed(() => conversation.activeRunId
  ? conversation.activities.filter((activity) => activity.runId === conversation.activeRunId && activity.tool !== null)
  : [])
const activeConversationTitle = computed(() => {
  const sessionId = conversation.session?.sessionId
  return conversation.conversationSummaries?.find((item) => item.id === sessionId)?.title
    || conversation.session?.targetRole
    || '求职准备对话'
})
const attachments = ref<ConversationAttachment[]>([])
const materialPickerOpen = ref(false)
const materialPickerPurpose = ref<ConversationWorkflow | null>(null)
const pendingWorkflow = ref<{
  workflow: Exclude<ConversationWorkflow, 'RESEARCH'>
  prompt: string
  jobResearchTaskId?: number
} | null>(null)
const profileFeedback = ref('')
const profileActionPending = ref(false)
const interviewPending = ref(false)
const analysisSavePendingId = ref<number | null>(null)
const analysisSaveFeedback = ref<Record<number, string>>({})
const analysisSavedResults = ref<Record<number, { resumeId: number; changeCount: number }>>({})
const conversationScroll = ref<HTMLElement | null>(null)
const editingMessageId = ref<number | null>(null)
const composerDraft = ref('')
const latestUserMessageId = computed(() => [...conversation.messages].reverse()
  .find((message) => message.role === 'USER')?.id ?? null)
const showThinking = computed(() => {
  if (!isStreaming.value) return false
  let latestUserIndex = -1
  for (let index = conversation.messages.length - 1; index >= 0; index -= 1) {
    if (conversation.messages[index].role === 'USER') {
      latestUserIndex = index
      break
    }
  }
  return !conversation.messages.slice(latestUserIndex + 1)
    .some((message) => message.role === 'ASSISTANT' && message.content.trim().length > 0)
})
const showAgentProgress = computed(() => isStreaming.value && activeActivities.value.length > 0)

watch(() => [route.params.id, route.query.workflow, route.query.resumeId, route.query.jobResearchTaskId], async ([id]) => {
  viewGeneration += 1
  attachments.value = []
  materialPickerOpen.value = false
  if (typeof id === 'string') {
    await conversation.activateRoute(Number(id))
  } else {
    conversation.resetConversation()
  }
  await consumeWorkflowQuery()
}, { immediate: true })
watch(
  () => [conversation.messages.length, conversation.resultCards.length, conversation.lastSequence],
  async () => {
    await nextTick()
    if (conversationScroll.value) conversationScroll.value.scrollTop = conversationScroll.value.scrollHeight
  },
)
onBeforeUnmount(() => {
  viewActive = false
  viewGeneration += 1
  conversation.cancelLoad()
})

function isMarketResultCard(card: ResultCard): card is MarketResultCard {
  return card.marketSummary !== undefined
}

function isProfileResultCard(card: ResultCard): card is ResultCard & { profileReadiness: ProfileReadinessResultPayload } {
  return card.profileReadiness !== undefined
}

async function selectMaterial(attachment: ConversationAttachment) {
  attachments.value = [...attachments.value.filter((item) => item.kind !== attachment.kind), attachment]
  if (attachment.kind === 'RESUME' && pendingWorkflow.value) {
    const pending = pendingWorkflow.value
    const hadSession = conversation.session !== null
    pendingWorkflow.value = null
    materialPickerPurpose.value = null
    materialPickerOpen.value = false
    await submit(pending.prompt, pending.jobResearchTaskId)
    if (hadSession && route.query.workflow) await clearWorkflowQuery()
  }
}

function removeMaterial(kind: ConversationAttachment['kind']) {
  attachments.value = attachments.value.filter((item) => item.kind !== kind)
}

function materialFields() {
  const resume = attachments.value.find((item): item is Extract<ConversationAttachment, { kind: 'RESUME' }> => item.kind === 'RESUME')
  const jobDescription = attachments.value.find((item): item is Extract<ConversationAttachment, { kind: 'JOB_DESCRIPTION' }> => item.kind === 'JOB_DESCRIPTION')
  return {
    resumeId: resume?.resumeId ?? null,
    ...(jobDescription ? { jobDescription: jobDescription.text, jobDescriptionName: jobDescription.name } : {}),
  }
}

async function submit(message: string, jobResearchTaskId?: number) {
  if (editingMessageId.value !== null) {
    const result = await conversation.editLatest(editingMessageId.value, message)
    if (result) cancelEdit()
    return
  }
  const generation = viewGeneration
  const workflowContext = jobResearchTaskId !== undefined ? { jobResearchTaskId } : {}
  if (!conversation.session) {
    const session = await conversation.create({ message, ...materialFields(), ...workflowContext })
    if (!session || !viewActive || generation !== viewGeneration) return
    attachments.value = []
    await router.push(`/conversations/${session.sessionId}`)
    return
  }
  const result = await conversation.send({ message, ...materialFields(), ...workflowContext })
  if (result) attachments.value = []
}

const workflowPrompts: Record<Exclude<ConversationWorkflow, 'RESEARCH'>, string> = {
  INTERVIEW: '请使用我刚选择的简历，继续开始模拟面试。',
  RESUME_OPTIMIZATION: '请使用我刚选择的简历，给出只基于真实内容的简历优化建议。',
  JOB_MATCH_DIAGNOSIS: '请使用我刚选择的简历，结合当前岗位洞察进行岗位匹配诊断。',
}

function openMaterialPicker() {
  pendingWorkflow.value = null
  materialPickerPurpose.value = null
  materialPickerOpen.value = true
}

function requestWorkflow(workflow: ConversationWorkflow, prompt: string, jobResearchTaskId?: number) {
  if (workflow === 'RESEARCH' || conversation.session?.resumeId) {
    void submit(prompt, jobResearchTaskId)
    return
  }
  pendingWorkflow.value = { workflow, prompt, ...(jobResearchTaskId !== undefined ? { jobResearchTaskId } : {}) }
  materialPickerPurpose.value = workflow
  materialPickerOpen.value = true
}

function requestResumeForWorkflow(workflow: ConversationWorkflow) {
  if (workflow === 'RESEARCH') return
  requestWorkflow(workflow, workflowPrompts[workflow])
}

function createResumeForWorkflow() {
  const pending = pendingWorkflow.value
  if (!pending) return
  const returnTo = typeof route.params.id === 'string' ? `/conversations/${route.params.id}` : '/prepare'
  void router.push({
    path: '/resumes/new',
    query: {
      returnTo,
      workflow: pending.workflow,
      ...(pending.jobResearchTaskId !== undefined
        ? { jobResearchTaskId: String(pending.jobResearchTaskId) }
        : {}),
    },
  })
}

async function consumeWorkflowQuery() {
  const workflow = workflowFromQuery(route.query.workflow)
  if (!workflow) return
  const resumeId = idFromQuery(route.query.resumeId)
  const jobResearchTaskId = idFromQuery(route.query.jobResearchTaskId)
  const pending = {
    workflow,
    prompt: workflowPrompts[workflow],
    ...(jobResearchTaskId !== undefined ? { jobResearchTaskId } : {}),
  }
  if (resumeId !== undefined) {
    attachments.value = [{ kind: 'RESUME', name: '已选择简历', resumeId }]
    pendingWorkflow.value = pending
    await selectMaterial(attachments.value[0])
    return
  }
  if (conversation.session?.resumeId) {
    await submit(pending.prompt, pending.jobResearchTaskId)
    await clearWorkflowQuery()
    return
  }
  requestWorkflow(workflow, pending.prompt, pending.jobResearchTaskId)
}

function workflowFromQuery(value: unknown): Exclude<ConversationWorkflow, 'RESEARCH'> | null {
  if (value === 'RESUME_DIAGNOSIS') return 'RESUME_OPTIMIZATION'
  return value === 'INTERVIEW' || value === 'RESUME_OPTIMIZATION' || value === 'JOB_MATCH_DIAGNOSIS'
    ? value
    : null
}

function idFromQuery(value: unknown): number | undefined {
  if (typeof value !== 'string' || value.trim() === '') return undefined
  const id = Number(value)
  return Number.isSafeInteger(id) && id > 0 ? id : undefined
}

function clearWorkflowQuery() {
  const path = typeof route.params.id === 'string' ? `/conversations/${route.params.id}` : '/prepare'
  return router.replace(path)
}

function toResumes() { void router.push('/resumes') }
function toResearch(jobResearchTaskId?: number | null) {
  const conversationId = conversation.session?.sessionId
  if (!jobResearchTaskId) { void router.push('/job-researches/new'); return }
  void router.push({ path: `/job-researches/${jobResearchTaskId}`, query: conversationId ? { conversationId } : {} })
}
async function toInterview(jobResearchTaskId?: number | null) {
  const session = conversation.session
  if (!session || interviewPending.value) return
  if (!session.resumeId) {
    requestWorkflow('INTERVIEW', jobResearchTaskId
      ? '请使用我选择的简历，结合刚才的岗位调研开始模拟面试。'
      : workflowPrompts.INTERVIEW)
    return
  }
  interviewPending.value = true
  profileFeedback.value = ''
  try {
    const interview = await createInterview({
      conversationId: session.sessionId,
      ...(session.resumeId ? { resumeId: session.resumeId } : {}),
      ...(jobResearchTaskId ? { jobResearchTaskId } : {}),
    })
    await router.push(`/interviews/${interview.id}`)
  } catch (caught) {
    profileFeedback.value = errorMessage(caught)
  } finally {
    interviewPending.value = false
  }
}
async function saveProfileWithMode(mode: 'NEW_VERSION' | 'OVERWRITE') {
  const session = conversation.session
  if (!session || profileActionPending.value) return
  profileActionPending.value = true
  profileFeedback.value = ''
  try {
    const title = session.resumeId ? undefined : session.targetRole ? `${session.targetRole} 简历` : undefined
    const saved = await saveTemporaryProfile(session.sessionId, title, mode, session.resumeId)
    conversation.markResumeSaved(saved.id)
    profileFeedback.value = `已保存为 ${saved.title} / V${saved.versionNo}`
  } catch (caught) {
    profileFeedback.value = errorMessage(caught)
  } finally {
    profileActionPending.value = false
  }
}
async function saveOptimizedResume(
  payload: NonNullable<ResultCard['conversationAnalysis']>,
  request: { mode: 'NEW_VERSION' | 'OVERWRITE'; selectedChangeIds: string[] },
) {
  if (!payload.analysisId || analysisSavePendingId.value !== null) return
  analysisSavePendingId.value = payload.analysisId
  analysisSaveFeedback.value = { ...analysisSaveFeedback.value, [payload.analysisId]: '' }
  try {
    const saved = await saveResumeOptimization(payload.analysisId, request)
    conversation.markResumeSaved(saved.id)
    analysisSavedResults.value = {
      ...analysisSavedResults.value,
      [payload.analysisId]: { resumeId: saved.id, changeCount: request.selectedChangeIds.length },
    }
    analysisSaveFeedback.value = {
      ...analysisSaveFeedback.value,
      [payload.analysisId]: `已应用 ${request.selectedChangeIds.length} 项修改`,
    }
  } catch (caught) {
    analysisSaveFeedback.value = {
      ...analysisSaveFeedback.value,
      [payload.analysisId]: errorMessage(caught),
    }
  } finally {
    analysisSavePendingId.value = null
  }
}
function retryRun() { void conversation.retry() }
function retryFailure(runId: string) { void conversation.retryFailure(runId) }
function retryDraft() { void conversation.retryLast() }
function reconnectRun() { conversation.reconnect() }
function reloadConversation() {
  if (typeof route.params.id === 'string') void conversation.load(Number(route.params.id))
}
function stopGeneration() { void conversation.stop() }
function beginEdit(message: ConversationMessage) {
  if (message.id === null) return
  editingMessageId.value = message.id
  composerDraft.value = message.content
  void nextTick(() => document.getElementById('conversation-message')?.focus())
}
function cancelEdit() {
  editingMessageId.value = null
  composerDraft.value = ''
}

function messageKey(message: ConversationMessage, index: number): string {
  if (message.role === 'ASSISTANT' && message.runId) return `assistant-${message.runId}`
  if (message.role === 'USER' && message.clientMessageKey) return `client-${message.clientMessageKey}`
  if (message.role === 'USER' && message.id !== null) return `id-${message.id}`
  if (message.clientMessageKey) return `client-${message.clientMessageKey}`
  if (message.id !== null) return `id-${message.id}`
  if (message.runId) return `${message.role.toLowerCase()}-${message.runId}`
  if (message.sequence !== undefined) return `sequence-${message.sequence}`
  return `${message.role.toLowerCase()}-index-${index}`
}
</script>

<template>
  <main class="conversation-page" :class="isEmpty ? 'is-empty' : 'is-focused'" id="main-content" tabindex="-1">
    <section class="conversation-main">
      <header v-if="!isEmpty" class="conversation-topbar">
        <div class="conversation-topbar-inner">
          <div>
            <span class="thread-status-dot" aria-hidden="true"></span>
            <strong>{{ activeConversationTitle }}</strong>
          </div>
          <small>{{ isStreaming ? '智面正在思考' : '智面助手' }}</small>
        </div>
      </header>
      <div ref="conversationScroll" class="conversation-scroll">
        <div v-if="conversation.isLoading" class="conversation-loading" aria-live="polite">正在恢复会话...</div>
        <ConversationHero v-else-if="isEmpty" :disabled="conversation.isSubmitting" :streaming="isStreaming" :attachments="attachments" @submit="submit" @capability="requestWorkflow" @stop="stopGeneration" @attachment="openMaterialPicker" @remove-attachment="removeMaterial" />
        <div v-else-if="!conversation.error" class="conversation-thread" aria-live="polite">
          <template v-for="(message, index) in conversation.messages" :key="messageKey(message, index)">
            <ConversationMessageItem
              :message="message"
              :message-key="messageKey(message, index)"
              :editable="message.role === 'USER' && message.id === latestUserMessageId && !isStreaming"
              @edit="beginEdit"
            />
            <ConversationResultCard
              v-if="message.role === 'ASSISTANT' && message.runId && marketCardsByRunId.get(message.runId)"
              :card="marketCardsByRunId.get(message.runId)!"
              :interview-pending="interviewPending"
              @action="toResearch"
              @interview="toInterview"
            />
            <ConversationResumeAnalysisCard
              v-if="message.role === 'ASSISTANT' && message.runId && analysisCardsByRunId.get(message.runId)?.conversationAnalysis"
              :payload="analysisCardsByRunId.get(message.runId)!.conversationAnalysis!"
              :save-pending="analysisSavePendingId === analysisCardsByRunId.get(message.runId)!.conversationAnalysis!.analysisId"
              :save-feedback="analysisSaveFeedback[analysisCardsByRunId.get(message.runId)!.conversationAnalysis!.analysisId ?? 0]"
              :saved-resume-id="analysisSavedResults[analysisCardsByRunId.get(message.runId)!.conversationAnalysis!.analysisId ?? 0]?.resumeId"
              :saved-change-count="analysisSavedResults[analysisCardsByRunId.get(message.runId)!.conversationAnalysis!.analysisId ?? 0]?.changeCount"
              @save="saveOptimizedResume(analysisCardsByRunId.get(message.runId)!.conversationAnalysis!, $event)"
            />
            <ConversationFailureCard
              v-if="message.role === 'ASSISTANT' && message.runId && failureCardsByRunId.get(message.runId)"
              :card="failureCardsByRunId.get(message.runId)!"
              :retry-pending="conversation.isSubmitting"
              @retry="retryFailure(message.runId!)"
            />
          </template>
          <div v-if="showThinking && !activeActivities.length" data-test="thinking-indicator" class="thinking-indicator" role="status">
            <span class="thinking-mark" aria-hidden="true"><i></i><i></i><i></i></span><span>思考中</span>
          </div>
          <AgentProgressCard v-if="showAgentProgress" :activities="activeActivities" :state="conversation.connectionState" />
          <p v-if="conversation.session && !conversation.messages.length" class="session-created">已记录你的准备目标。继续补充目标岗位、经历或想重点练习的内容。</p>
          <ProfileActionCard v-if="latestProfileResultCard" :key="`${latestProfileResultCard.runId}-${latestProfileResultCard.sequence}`" :payload="latestProfileResultCard.profileReadiness" :existing-resume-id="conversation.session?.resumeId" :save-pending="profileActionPending" :interview-pending="interviewPending" @resumes="toResumes" @select-resume="requestResumeForWorkflow" @save="saveProfileWithMode" @start-interview="toInterview(latestProfileResultCard.jobResearchTaskId)" />
          <p v-if="profileFeedback" class="profile-feedback" role="status">{{ profileFeedback }}</p>
          <p v-for="card in unknownResultCards" :key="`${card.runId}-${card.sequence}`" class="event-summary">{{ card.summary || card.title || '智面已生成一条准备建议。' }}</p>
        </div>
        <div v-if="conversation.error" class="conversation-error" role="alert"><AlertTriangle :size="20" /><p>{{ conversation.error }}</p><button v-if="hasRetry" type="button" @click="retryRun"><RefreshCw :size="17" />重试</button><button v-else-if="hasReconnect" type="button" @click="reconnectRun"><Wifi :size="17" />重新连接</button><button v-else-if="hasDraftRetry" type="button" @click="retryDraft"><RefreshCw :size="17" />重试</button><button v-else type="button" @click="reloadConversation"><RefreshCw :size="17" />重新加载</button></div>
      </div>
      <div v-if="!isEmpty" class="composer-wrap">
        <ChatComposer :disabled="conversation.isLoading || conversation.isSubmitting" :streaming="isStreaming" :editing="editingMessageId !== null" :draft="composerDraft" :attachments="attachments" @submit="submit" @stop="stopGeneration" @attachment="openMaterialPicker" @remove-attachment="removeMaterial" @cancel-edit="cancelEdit" />
      </div>
    </section>
    <ConversationMaterialPicker :open="materialPickerOpen" :purpose="materialPickerPurpose" @close="materialPickerOpen = false" @select="selectMaterial" @create-resume="createResumeForWorkflow" />
  </main>
</template>
