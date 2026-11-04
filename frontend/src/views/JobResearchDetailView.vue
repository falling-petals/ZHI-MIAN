<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ArrowLeft, ChevronDown, ChevronUp, ExternalLink, FileSearch, MessageSquareText, Search, SendHorizontal } from 'lucide-vue-next'
import { useRoute, useRouter } from 'vue-router'
import { getJobResearch, getJobResearchLogs, getJobResearchResult } from '../api/jobResearch'
import { errorMessage } from '../api/http'
import type { JobPosting, JobResearch, JobResearchLog, JobResearchResult } from '../types/api'
import TaskStatusPanel from '../components/TaskStatusPanel.vue'
import { useConversationStore } from '../stores/conversation'

const props = defineProps<{ id: string }>()
const route = useRoute()
const router = useRouter()
const conversation = useConversationStore()
const sourceConversationId = computed(() => typeof route.query.conversationId === 'string' ? route.query.conversationId : null)
const task = ref<JobResearch | null>(null)
const logs = ref<JobResearchLog[]>([])
const result = ref<JobResearchResult | null>(null)
const error = ref('')
const showAllSources = ref(false)
const followUp = ref('')
const followUpPending = ref(false)
const followUpError = ref('')
let timer: ReturnType<typeof setInterval> | undefined

const terminal = computed(() => task.value !== null && ['SUCCEEDED', 'FAILED', 'INSUFFICIENT_SAMPLES'].includes(task.value.status))
const visiblePostings = computed(() => showAllSources.value ? result.value?.postings ?? [] : result.value?.postings.slice(0, 5) ?? [])
const hasMoreSources = computed(() => (result.value?.postings.length ?? 0) > 5)
const conversationRoute = computed(() => sourceConversationId.value ? `/conversations/${sourceConversationId.value}` : '/prepare')
const resumeAnalysisRoute = computed(() => sourceConversationId.value ? ({
  path: `/conversations/${sourceConversationId.value}`,
  query: { workflow: 'JOB_MATCH_DIAGNOSIS', jobResearchTaskId: props.id },
}) : ({ path: '/prepare', query: { workflow: 'JOB_MATCH_DIAGNOSIS', jobResearchTaskId: props.id } }))
const followUpSuggestions = ['按优先级给我一份学习路线', '这些岗位面试最该准备什么', '结合我的简历分析能力差距']

const stepLabels: Record<string, string> = {
  searchJobs: '搜索公开岗位',
  fetchJobDetail: '阅读岗位详情',
  extractJobRequirements: '提取任职要求',
  deduplicateJobs: '整理有效样本',
  summarizeMarketDemand: '归纳市场需求',
  persistAgentResult: '保存调研结果',
}

const statusLabels: Record<JobResearchLog['status'], string> = {
  RUNNING: '处理中',
  SUCCEEDED: '已完成',
  FAILED: '未完成',
}

async function refresh() {
  try {
    task.value = await getJobResearch(props.id)
    logs.value = await getJobResearchLogs(props.id)
    if (task.value.status === 'SUCCEEDED') result.value = await getJobResearchResult(props.id)
    error.value = ''
    if (terminal.value && timer) {
      clearInterval(timer)
      timer = undefined
    }
  } catch (caught) {
    error.value = errorMessage(caught)
    if (timer) {
      clearInterval(timer)
      timer = undefined
    }
  }
}

function sourceCompany(posting: JobPosting) {
  const company = posting.company?.trim()
  if (company && company !== '待确认') return company
  const sourceName = posting.sourceName?.trim()
  return sourceName && sourceName !== '待确认' ? sourceName : '公开招聘信息'
}

function stepSummary(log: JobResearchLog) {
  const summary = log.outputSummary ?? ''
  const count = summary.match(/\d+/)?.[0]
  if (summary.startsWith('returned') && count) return `找到 ${count} 个候选岗位`
  if (summary.startsWith('read')) return '岗位详情读取完成'
  if (summary.startsWith('extracted') && count) return `提取出 ${count} 项核心要求`
  if (summary.startsWith('retained') && count) return `保留 ${count} 个有效样本`
  if (summary.startsWith('generated')) return '市场需求摘要已生成'
  if (summary.startsWith('saved') && count) return `已整理 ${count} 份公开岗位样本`
  if (log.status === 'FAILED') return '该步骤未能完成'
  if (log.status === 'RUNNING') return '正在处理这一步'
  return '该步骤已完成'
}

async function askResearch(question = followUp.value) {
  const message = question.trim()
  if (!message || !sourceConversationId.value || followUpPending.value) return
  followUpPending.value = true
  followUpError.value = ''
  try {
    const conversationId = Number(sourceConversationId.value)
    await conversation.activateRoute(conversationId)
    const sent = await conversation.send({ message })
    if (sent) await router.push(`/conversations/${conversationId}`)
  } catch (caught) {
    followUpError.value = errorMessage(caught)
  } finally {
    followUpPending.value = false
  }
}

onMounted(() => {
  void refresh()
  timer = setInterval(() => void refresh(), 2000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<template>
  <main class="workspace research-report">
    <header class="page-header research-header">
      <div>
        <p class="eyebrow">岗位洞察报告</p>
        <h1>{{ task?.role || '岗位调研详情' }}</h1>
        <p v-if="task">
          <span>{{ task.city }}</span>
          <span v-if="task.keywords">关注 {{ task.keywords }}</span>
        </p>
        <p v-else>正在读取任务信息</p>
      </div>
      <RouterLink class="button-link secondary" :to="conversationRoute">
        <ArrowLeft :size="17" />{{ sourceConversationId ? '返回准备会话' : '返回智面助手' }}
      </RouterLink>
    </header>

    <p v-if="error" class="form-error research-error">{{ error }}</p>

    <template v-else-if="task">
      <TaskStatusPanel :status="task.status" :sample-count="task.sampleCount" />

      <section v-if="task.status === 'SUCCEEDED'" class="research-result">
        <article class="market-overview">
          <div class="market-overview-heading">
            <div>
              <p class="eyebrow">市场结论</p>
              <h2>这类岗位正在找什么样的人</h2>
            </div>
            <span>{{ task.sampleCount }} 份公开样本</span>
          </div>
          <p class="market-summary">{{ result?.summary.summary || '正在读取市场摘要...' }}</p>

          <div class="market-skill-grid">
            <section>
              <p>进入面试的基础</p>
              <h3>必备技能</h3>
              <div class="research-chips">
                <span v-for="skill in result?.summary.requiredSkills" :key="skill">{{ skill }}</span>
              </div>
            </section>
            <section>
              <p>拉开候选人差距</p>
              <h3>加分技能</h3>
              <div class="research-chips is-preferred">
                <span v-for="skill in result?.summary.preferredSkills" :key="skill">{{ skill }}</span>
              </div>
            </section>
            <section>
              <p>简历和回答中应关注</p>
              <h3>市场关键词</h3>
              <div class="research-chips is-keyword">
                <span v-for="keyword in result?.summary.marketKeywords" :key="keyword">{{ keyword }}</span>
              </div>
            </section>
          </div>

          <div class="research-next-actions">
            <RouterLink class="button-link" :to="resumeAnalysisRoute"><FileSearch :size="18" />岗位匹配诊断</RouterLink>
            <RouterLink class="button-link secondary" :to="conversationRoute"><MessageSquareText :size="18" />{{ sourceConversationId ? '返回会话，准备针对性面试' : '让智面帮我准备面试' }}</RouterLink>
          </div>
        </article>

        <section v-if="sourceConversationId" class="research-follow-up" aria-labelledby="research-follow-up-title">
          <div><p class="eyebrow">继续问智面</p><h2 id="research-follow-up-title">基于这份调研继续准备</h2></div>
          <div class="research-follow-up-suggestions">
            <button v-for="suggestion in followUpSuggestions" :key="suggestion" type="button" :disabled="followUpPending" @click="askResearch(suggestion)">{{ suggestion }}</button>
          </div>
          <form data-test="research-follow-up-form" @submit.prevent="askResearch()">
            <label class="sr-only" for="research-follow-up">继续提问</label>
            <input id="research-follow-up" v-model="followUp" data-test="research-follow-up" :disabled="followUpPending" placeholder="例如：我应该先补哪项能力？">
            <button class="icon-button" type="submit" :disabled="followUpPending || !followUp.trim()" aria-label="发送追问" title="发送追问"><SendHorizontal :size="18" /></button>
          </form>
          <p v-if="followUpError" class="form-error" role="alert">{{ followUpError }}</p>
        </section>

        <section class="research-sources" aria-labelledby="research-sources-title">
          <div class="research-section-heading">
            <div>
              <p class="eyebrow">调研依据</p>
              <h2 id="research-sources-title">代表性岗位样本</h2>
              <p>保留公开链接，方便查看结论来自哪些真实岗位。</p>
            </div>
            <Search :size="22" aria-hidden="true" />
          </div>
          <ol class="research-source-list">
            <li v-for="(posting, index) in visiblePostings" :key="posting.id">
              <span class="source-index">{{ String(index + 1).padStart(2, '0') }}</span>
              <div>
                <a :href="posting.sourceUrl" target="_blank" rel="noreferrer">
                  {{ posting.title }}<ExternalLink :size="15" />
                </a>
                <p>{{ sourceCompany(posting) }}</p>
              </div>
            </li>
          </ol>
          <button
            v-if="hasMoreSources"
            data-testid="toggle-sources"
            class="source-toggle"
            type="button"
            :aria-expanded="showAllSources"
            @click="showAllSources = !showAllSources"
          >
            <ChevronUp v-if="showAllSources" :size="17" />
            <ChevronDown v-else :size="17" />
            {{ showAllSources ? '收起到代表来源' : `查看全部 ${result?.postings.length ?? 0} 个来源` }}
          </button>
        </section>

        <details data-testid="agent-process" class="agent-process">
          <summary>
            <span>查看 Agent 调研过程</span>
            <small>共 {{ logs.length }} 个处理步骤</small>
          </summary>
          <ol>
            <li v-for="log in logs" :key="log.id">
              <span class="process-state" :data-state="log.status">{{ statusLabels[log.status] }}</span>
              <div>
                <strong>{{ stepLabels[log.stepName] || '处理岗位信息' }}</strong>
                <p>{{ stepSummary(log) }}</p>
              </div>
            </li>
          </ol>
        </details>
      </section>

      <section v-else-if="task.status === 'FAILED' || task.status === 'INSUFFICIENT_SAMPLES'" class="failure-card research-terminal-card">
        <p class="eyebrow">任务未完成</p>
        <h2>{{ task.status === 'FAILED' ? '本次调研没有完成' : '有效样本暂时不足' }}</h2>
        <p>{{ task.failureReason || '当前公开来源不足以形成可信的岗位洞察。可以调整岗位名称或城市后再试一次。' }}</p>
        <RouterLink class="button-link" to="/job-researches/new">调整条件重新调研</RouterLink>
      </section>

      <section v-else class="waiting-card research-waiting-card">
        <span class="research-waiting-icon" aria-hidden="true"><Search :size="24" /></span>
        <p class="eyebrow">Agent 正在调研</p>
        <h2>正在建立岗位能力样本</h2>
        <p>系统正在检索公开岗位、读取有效描述并归纳能力需求。通常需要几十秒，最长约 2 分钟。</p>
        <div class="research-waiting-track" aria-hidden="true"><span></span></div>
        <small>无需停留在当前页面，回来后结果会自动刷新。</small>
      </section>
    </template>

    <section v-else class="waiting-card research-waiting-card">
      <span class="research-waiting-icon" aria-hidden="true"><Search :size="24" /></span>
      <p>正在读取调研任务...</p>
    </section>
  </main>
</template>
