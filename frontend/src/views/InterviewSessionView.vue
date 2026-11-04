<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ArrowLeft, CheckCircle2, LoaderCircle, Send, Square } from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import { errorMessage } from '../api/http'
import { finishInterview, getInterview, submitInterviewAnswer } from '../api/interview'
import type { InterviewSession } from '../types/api'
import InterviewChat from '../components/InterviewChat.vue'
import InterviewVoiceInput from '../components/InterviewVoiceInput.vue'

const props = defineProps<{ id: string }>()
const router = useRouter()
const session = ref<InterviewSession | null>(null)
const answer = ref('')
const error = ref('')
const loading = ref(true)
const submitting = ref(false)
const ending = ref(false)
const speechBusy = ref(false)
const answerInput = ref<HTMLTextAreaElement | null>(null)
const answeredCount = computed(() => session.value?.turns.filter(turn => Boolean(turn.answer)).length ?? 0)
const pendingQuestion = computed(() => session.value?.turns.find(turn => !turn.answer) ?? null)
const canSubmit = computed(() => answer.value.trim().length > 0 && answer.value.trim().length <= 4000)

onMounted(() => void load())

async function load() {
  loading.value = true
  try {
    session.value = await getInterview(props.id)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!canSubmit.value || submitting.value || ending.value || speechBusy.value) return
  submitting.value = true
  error.value = ''
  const scroll = document.querySelector('.interview-live-scroll') as HTMLElement | null
  const previousScrollTop = scroll?.scrollTop ?? 0
  try {
    await submitInterviewAnswer(props.id, answer.value.trim())
    answer.value = ''
    await load()
    await nextTick()
    const refreshedScroll = document.querySelector('.interview-live-scroll') as HTMLElement | null
    if (refreshedScroll) refreshedScroll.scrollTop = Math.max(previousScrollTop, refreshedScroll.scrollHeight - refreshedScroll.clientHeight)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}

async function finish() {
  if (!answeredCount.value || submitting.value || ending.value || speechBusy.value) return
  ending.value = true
  error.value = ''
  try {
    await finishInterview(props.id)
    await router.push(`/interviews/${props.id}/report`)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    ending.value = false
  }
}

async function insertTranscription(text: string) {
  const value = text.trim()
  if (!value) return
  const current = answer.value
  const cursor = answerInput.value?.selectionStart ?? current.length
  const before = current.slice(0, cursor)
  const after = current.slice(cursor)
  const prefix = before && !/\s$/.test(before) ? '\n' : ''
  const suffix = after && !/^\s/.test(after) ? '\n' : ''
  answer.value = `${before}${prefix}${value}${suffix}${after}`
  const nextCursor = before.length + prefix.length + value.length
  await nextTick()
  answerInput.value?.focus()
  answerInput.value?.setSelectionRange(nextCursor, nextCursor)
}
</script>

<template>
  <main class="interview-live-page" id="main-content" tabindex="-1">
    <header class="interview-live-header">
      <RouterLink class="icon-button" to="/interviews" aria-label="返回面试记录" title="返回面试记录"><ArrowLeft :size="20" /></RouterLink>
      <div class="interview-live-title"><span class="interview-badge"><CheckCircle2 :size="15" />模拟面试</span><strong>第 {{ answeredCount + 1 }} 轮</strong><small>{{ session?.status === 'COMPLETED' ? '已结束' : '进行中' }}</small></div>
      <button v-if="session?.status === 'IN_PROGRESS'" class="interview-finish" type="button" :disabled="!answeredCount || submitting || ending || speechBusy" @click="finish">{{ ending ? '正在生成复盘…' : '结束面试' }}</button>
      <span v-else class="interview-finished-label">已完成</span>
    </header>

    <section class="interview-live-meta"><span>目标岗位：{{ session?.targetRole || '求职岗位' }}</span><span v-if="session?.jobResearchTaskId">已复用岗位调研</span><span v-else>基于目标岗位开始</span></section>
    <div v-if="loading" class="interview-loading" role="status"><LoaderCircle :size="20" />正在恢复面试上下文…</div>
    <p v-else-if="error" class="form-error interview-error">{{ error }}</p>
    <template v-else-if="session">
      <section class="interview-live-scroll"><InterviewChat :turns="session.turns" /><div v-if="submitting" class="interview-thinking" role="status"><LoaderCircle :size="17" />正在思考下一轮问题…</div></section>
      <form v-if="pendingQuestion && session.status === 'IN_PROGRESS'" class="interview-answer-bar" @submit.prevent="submit">
        <label><span>你的回答</span><textarea ref="answerInput" v-model="answer" maxlength="4000" placeholder="结合具体情境、你的行动和结果来回答…" /></label>
        <div class="interview-answer-actions">
          <small>{{ answer.trim().length }}/4000</small>
          <InterviewVoiceInput :interview-id="id" @transcribed="insertTranscription" @busy-change="speechBusy = $event" />
          <button type="submit" :disabled="!canSubmit || submitting || speechBusy"><Send :size="17" />{{ submitting ? '思考中…' : '提交回答' }}</button>
        </div>
      </form>
      <section v-else-if="session.status === 'IN_PROGRESS'" class="interview-next-card"><Square :size="17" />本轮反馈已保存，可以结束面试并生成复盘。</section>
      <RouterLink v-else class="button-link" :to="`/interviews/${id}/report`">查看完整面试复盘</RouterLink>
    </template>
  </main>
</template>
