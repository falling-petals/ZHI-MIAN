<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, MessagesSquare } from 'lucide-vue-next'
import { errorMessage } from '../api/http'
import { createInterview } from '../api/interview'
import { listCompletedJobResearches } from '../api/jobResearch'
import { listResumes } from '../api/resume'
import type { JobResearch, Resume } from '../types/api'

const route = useRoute()
const router = useRouter()
const resumes = ref<Resume[]>([])
const researches = ref<JobResearch[]>([])
const conversationId = computed(() => queryNumber(route.query.conversationId))
const resumeId = ref<number>()
const taskId = ref<number | undefined>(queryNumber(route.query.jobResearchTaskId))
const error = ref('')
const submitting = ref(false)

onMounted(async () => {
  try {
    const resumeRequest = conversationId.value ? Promise.resolve([]) : listResumes()
    ;[resumes.value, researches.value] = await Promise.all([resumeRequest, listCompletedJobResearches()])
  } catch (caught) {
    error.value = errorMessage(caught)
  }
})

async function start() {
  if (!conversationId.value) {
    await router.push('/prepare')
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const session = await createInterview({
      conversationId: conversationId.value,
      ...(resumeId.value ? { resumeId: resumeId.value } : {}),
      ...(taskId.value ? { jobResearchTaskId: taskId.value } : {}),
    })
    await router.push(`/interviews/${session.id}`)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}

function queryNumber(value: unknown): number | undefined {
  const raw = Array.isArray(value) ? value[0] : value
  if (typeof raw !== 'string' || !/^\d+$/.test(raw)) return undefined
  const parsed = Number(raw)
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined
}
</script>

<template>
  <main class="workspace">
    <header class="page-header">
      <div><p class="eyebrow">04 / 文字面试</p><h1>开始一场模拟面试</h1><p>题目将围绕候选资料和岗位市场要求生成。</p></div>
      <RouterLink v-if="conversationId" class="button-link secondary" :to="`/conversations/${conversationId}`"><ArrowLeft :size="18" />返回准备会话</RouterLink>
    </header>
    <form class="editor-form selector-form" @submit.prevent="start">
      <div v-if="conversationId" class="conversation-source"><MessagesSquare :size="20" /><div><strong>使用会话临时资料</strong><p>无需先保存简历，直接使用本次准备会话中的岗位、项目和技能。</p></div></div>
      <label v-else>选择简历<select v-model.number="resumeId" required><option :value="undefined" disabled>请选择简历版本</option><option v-for="resume in resumes" :key="resume.id" :value="resume.id">{{ resume.title }} / V{{ resume.versionNo }}</option></select></label>
      <label>选择岗位调研<select v-model.number="taskId" required><option :value="undefined" disabled>请选择已完成调研</option><option v-for="task in researches" :key="task.id" :value="task.id">{{ task.role }} / {{ task.city }}</option></select></label>
      <div class="form-actions"><p v-if="error" class="form-error">{{ error }}</p><button :disabled="submitting">{{ submitting ? '正在准备题目...' : '开始面试' }}</button></div>
    </form>
  </main>
</template>
