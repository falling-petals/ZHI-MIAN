<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import { BriefcaseBusiness, FilePlus2, FileText, LoaderCircle, Upload, X } from 'lucide-vue-next'
import { errorMessage } from '../api/http'
import { listResumes, parseJobDescription, uploadResume } from '../api/resume'
import type { ConversationAttachment, ConversationWorkflow, Resume } from '../types/api'

const props = defineProps<{ open: boolean; purpose?: ConversationWorkflow | null }>()
const emit = defineEmits<{ close: []; select: [attachment: ConversationAttachment]; createResume: [] }>()
const resumes = ref<Resume[]>([])
const loading = ref(false)
const feedback = ref('')
const resumeInput = ref<HTMLInputElement | null>(null)
const jdInput = ref<HTMLInputElement | null>(null)
const picker = ref<HTMLElement | null>(null)
const purposeTitle: Record<Exclude<ConversationWorkflow, 'RESEARCH'>, string> = {
  INTERVIEW: '选择用于模拟面试的简历',
  RESUME_OPTIMIZATION: '选择需要优化的简历',
  JOB_MATCH_DIAGNOSIS: '选择用于岗位匹配诊断的简历',
}

watch(() => props.open, async (open) => {
  if (!open) return
  await nextTick()
  picker.value?.focus()
  feedback.value = ''
  loading.value = true
  try { resumes.value = await listResumes() }
  catch (caught) { feedback.value = errorMessage(caught) }
  finally { loading.value = false }
})

function chooseResume(resume: Resume) {
  emit('select', { kind: 'RESUME', name: resume.title, resumeId: resume.id })
  emit('close')
}

async function uploadResumeFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  loading.value = true; feedback.value = ''
  try {
    const title = file.name.replace(/\.pdf$/i, '') || '上传简历'
    chooseResume(await uploadResume(file, { title, targetRole: undefined, targetCity: undefined }))
  } catch (caught) { feedback.value = errorMessage(caught) }
  finally { loading.value = false }
}

async function uploadJobDescription(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  loading.value = true; feedback.value = ''
  try {
    const material = await parseJobDescription(file)
    emit('select', { kind: 'JOB_DESCRIPTION', name: material.name, text: material.text })
    emit('close')
  } catch (caught) { feedback.value = errorMessage(caught) }
  finally { loading.value = false }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="material-overlay" @click.self="emit('close')">
      <section ref="picker" class="material-picker" role="dialog" aria-modal="true" aria-labelledby="material-picker-title" tabindex="-1" @keydown.esc="emit('close')">
        <header><div><p>{{ purpose ? '选择简历' : '添加资料' }}</p><h2 id="material-picker-title">{{ purpose && purpose !== 'RESEARCH' ? purposeTitle[purpose] : '为这次对话选择上下文' }}</h2></div><button class="icon-button" type="button" aria-label="关闭" title="关闭" @click="emit('close')"><X :size="18" /></button></header>
        <div class="material-options">
          <button type="button" :disabled="loading" @click="resumeInput?.click()"><Upload :size="19" /><span><strong>上传 PDF 简历</strong><small>保存到我的简历并用于本次对话</small></span></button>
          <button v-if="purpose" type="button" :disabled="loading" @click="emit('createResume')"><FilePlus2 :size="19" /><span><strong>新建简历</strong><small>填写完成后自动继续当前任务</small></span></button>
          <button v-else type="button" :disabled="loading" @click="jdInput?.click()"><BriefcaseBusiness :size="19" /><span><strong>上传岗位 JD</strong><small>只作为本次会话资料</small></span></button>
        </div>
        <input ref="resumeInput" class="sr-only" type="file" accept="application/pdf,.pdf" @change="uploadResumeFile">
        <input ref="jdInput" class="sr-only" type="file" accept="application/pdf,.pdf" @change="uploadJobDescription">
        <div class="material-existing">
          <div class="material-section-title"><span>我的简历</span><LoaderCircle v-if="loading" class="progress-running" :size="16" /></div>
          <button v-for="resume in resumes" :key="resume.id" :data-resume-id="resume.id" type="button" :disabled="loading" @click="chooseResume(resume)"><FileText :size="18" /><span><strong>{{ resume.title }}</strong><small>V{{ resume.versionNo }}<template v-if="resume.targetRole"> · {{ resume.targetRole }}</template></small></span></button>
          <p v-if="!loading && !resumes.length" class="material-empty">还没有已保存的简历</p>
        </div>
        <p v-if="feedback" class="material-feedback" role="alert">{{ feedback }}</p>
      </section>
    </div>
  </Teleport>
</template>
