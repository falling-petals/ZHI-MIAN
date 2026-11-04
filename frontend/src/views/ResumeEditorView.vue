<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ChevronDown, CircleCheck, Download, Plus, Save, Trash2, Upload } from 'lucide-vue-next'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { createResume, getResume, parseResumeFile, updateResume } from '../api/resume'
import { errorMessage } from '../api/http'
import type { ResumeStructuredData } from '../types/api'
import { generateRawText } from '../utils/resumeRawText'
import EntrySection from '../components/resume-editor/EntrySection.vue'
import PolishableTextarea from '../components/resume-editor/PolishableTextarea.vue'
import SkillTagInput from '../components/resume-editor/SkillTagInput.vue'
import ResumePrintPreview from '../components/resume-editor/ResumePrintPreview.vue'
import { resolveResumePrintScale } from '../utils/resumePrint'

type EducationEntry = { school: string; degree: string; major: string; period: string }
type WorkEntry = {
  organization: string
  role: string
  period: string
  description: string
  highlights: string[]
}
type ProjectEntry = {
  name: string
  period: string
  role: string
  background: string
  technologyStack: string
  result: string
  description: string
  highlights: string[]
}

const router = useRouter()
const route = useRoute()
const title = ref('')
const form = reactive({
  contact: { name: '', city: '', phone: '', email: '' },
  targetRole: '',
  targetIndustry: '',
  expectedSalary: '',
  skills: [] as string[],
  education: [] as EducationEntry[],
  workExperience: [] as WorkEntry[],
  projects: [] as ProjectEntry[],
  honors: [] as string[],
})
const expandedEntry = ref<string | null>(null)
const parseState = ref<'idle' | 'parsing' | 'success' | 'failed'>('idle')
const parsedFileName = ref('')
const error = ref('')
const submitting = ref(false)
const loading = ref(false)
const savedSnapshot = ref('')
const justSaved = ref(false)
const printPreview = ref<InstanceType<typeof ResumePrintPreview> | null>(null)
const printError = ref('')

const editingId = computed(() => typeof route.params.id === 'string' ? Number(route.params.id) : null)
const isEditing = computed(() => editingId.value !== null)
const returnTo = computed(() => {
  const value = typeof route.query.returnTo === 'string' ? route.query.returnTo : '/resumes'
  return value.startsWith('/') && !value.startsWith('//') ? value : '/resumes'
})
const missing = computed(() => {
  const items: string[] = []
  if (!form.contact.name.trim()) items.push('姓名')
  if (!title.value.trim()) items.push('简历名称')
  if (!form.targetRole.trim()) items.push('目标岗位')
  if (!form.skills.some((skill) => skill.trim())) items.push('至少一项技能')
  if (!form.education.some((entry) => entry.school.trim())) items.push('至少一段教育经历')
  return items
})
const canSave = computed(() => missing.value.length === 0)
const polishContext = computed(() => ({ targetRole: form.targetRole, skills: form.skills }))
const printData = computed(() => toStructuredData())

function emptyEducation(): EducationEntry {
  return { school: '', degree: '', major: '', period: '' }
}

function emptyProject(): ProjectEntry {
  return {
    name: '',
    period: '',
    role: '',
    background: '',
    technologyStack: '',
    result: '',
    description: '',
    highlights: [],
  }
}

function emptyWork(): WorkEntry {
  return { organization: '', role: '', period: '', description: '', highlights: [] }
}

function addEducation() {
  form.education.push(emptyEducation())
  expandedEntry.value = `education-${form.education.length - 1}`
}

function addProject() {
  form.projects.push(emptyProject())
  expandedEntry.value = `projects-${form.projects.length - 1}`
}

function addWork() {
  form.workExperience.push(emptyWork())
  expandedEntry.value = `work-${form.workExperience.length - 1}`
}

function removeEntry<T>(entries: T[], index: number, key: string) {
  entries.splice(index, 1)
  if (expandedEntry.value === key) expandedEntry.value = null
}

function toggleEntry(key: string) {
  expandedEntry.value = expandedEntry.value === key ? null : key
}

function summary(parts: string[], fallback: string) {
  return parts.map((part) => part.trim()).filter(Boolean).join(' · ') || fallback
}

function updateHighlights(entry: { highlights: string[] }, value: string) {
  entry.highlights = value.split(/\r?\n/).map((item) => item.trim().slice(0, 200)).filter(Boolean).slice(0, 20)
}

function clean(value: string): string | null {
  return value.trim() ? value.trim() : null
}

function toStructuredData(): ResumeStructuredData {
  return {
    contact: {
      name: clean(form.contact.name),
      city: clean(form.contact.city),
      phone: clean(form.contact.phone),
      email: clean(form.contact.email),
    },
    targetRole: clean(form.targetRole),
    targetIndustry: clean(form.targetIndustry),
    expectedSalary: clean(form.expectedSalary),
    skills: [...form.skills],
    education: form.education.map((entry) => ({
      school: clean(entry.school),
      degree: clean(entry.degree),
      major: clean(entry.major),
      period: clean(entry.period),
    })),
    workExperience: form.workExperience.map((entry) => ({
      organization: clean(entry.organization),
      role: clean(entry.role),
      period: clean(entry.period),
      description: clean(entry.description),
      highlights: entry.highlights.filter((item) => item.trim()),
    })),
    projects: form.projects.map((entry) => ({
      name: clean(entry.name),
      period: clean(entry.period),
      role: clean(entry.role),
      background: clean(entry.background),
      technologyStack: clean(entry.technologyStack),
      result: clean(entry.result),
      description: clean(entry.description),
      highlights: entry.highlights.filter((item) => item.trim()),
    })),
    honors: form.honors.filter((item) => item.trim()),
  }
}

function fillFromStructured(data: ResumeStructuredData | null | undefined) {
  if (!data) return
  form.contact.name = data.contact?.name ?? ''
  form.contact.city = data.contact?.city ?? ''
  form.contact.phone = data.contact?.phone ?? ''
  form.contact.email = data.contact?.email ?? ''
  form.targetRole = data.targetRole ?? ''
  form.targetIndustry = data.targetIndustry ?? ''
  form.expectedSalary = data.expectedSalary ?? ''
  form.skills = [...(data.skills ?? [])]
  form.education = (data.education ?? []).map((entry) => ({
    school: entry.school ?? '',
    degree: entry.degree ?? '',
    major: entry.major ?? '',
    period: entry.period ?? '',
  }))
  form.workExperience = (data.workExperience ?? []).map((entry) => ({
    organization: entry.organization ?? '',
    role: entry.role ?? '',
    period: entry.period ?? '',
    description: entry.description ?? '',
    highlights: [...(entry.highlights ?? [])],
  }))
  form.projects = (data.projects ?? []).map((entry) => ({
    name: entry.name ?? '',
    period: entry.period ?? '',
    role: entry.role ?? '',
    background: entry.background ?? '',
    technologyStack: entry.technologyStack ?? '',
    result: entry.result ?? '',
    description: entry.description ?? '',
    highlights: [...(entry.highlights ?? [])],
  }))
  form.honors = [...(data.honors ?? [])]
}

async function parsePdf(file: File) {
  parsedFileName.value = file.name
  parseState.value = 'parsing'
  try {
    const result = await parseResumeFile(file)
    fillFromStructured(result.structuredData)
    parseState.value = 'success'
  } catch {
    parseState.value = 'failed'
  }
}

async function importPdf(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (file) await parsePdf(file)
}

async function dropPdf(event: DragEvent) {
  const file = event.dataTransfer?.files?.[0]
  if (file) await parsePdf(file)
}

function snapshot() {
  return JSON.stringify({ title: title.value, form })
}

onMounted(async () => {
  window.addEventListener('afterprint', clearPrintState)
  if (editingId.value !== null) {
    loading.value = true
    try {
      const resume = await getResume(editingId.value)
      title.value = resume.title
      fillFromStructured(resume.structuredData)
      if (!form.targetRole) form.targetRole = resume.targetRole ?? ''
      if (!form.contact.city) form.contact.city = resume.targetCity ?? ''
    } catch (caught) {
      error.value = errorMessage(caught)
    } finally {
      loading.value = false
    }
  }
  savedSnapshot.value = snapshot()
})

onBeforeUnmount(() => window.removeEventListener('afterprint', clearPrintState))

onBeforeRouteLeave(() => {
  if (justSaved.value || snapshot() === savedSnapshot.value) return true
  return window.confirm('有未保存的修改，确定离开吗？')
})

async function submit() {
  if (!canSave.value) return
  error.value = ''
  submitting.value = true
  try {
    const structuredData = toStructuredData()
    const rawText = generateRawText(structuredData)
    const input = {
      title: title.value.trim(),
      rawText,
      targetRole: form.targetRole.trim(),
      targetCity: form.contact.city.trim(),
      structuredData,
    }
    const saved = editingId.value !== null
      ? await updateResume(editingId.value, input)
      : await createResume(input)
    justSaved.value = true
    const workflow = normalizedWorkflow(route.query.workflow)
    if (workflow && editingId.value === null) {
      const jobResearchTaskId = validQueryId(route.query.jobResearchTaskId)
      await router.push({
        path: returnTo.value,
        query: {
          workflow,
          resumeId: String(saved.id),
          ...(jobResearchTaskId ? { jobResearchTaskId } : {}),
        },
      })
    } else {
      await router.push(returnTo.value)
    }
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}

function normalizedWorkflow(value: unknown): 'INTERVIEW' | 'RESUME_OPTIMIZATION' | 'JOB_MATCH_DIAGNOSIS' | null {
  if (value === 'RESUME_DIAGNOSIS') return 'RESUME_OPTIMIZATION'
  return value === 'INTERVIEW' || value === 'RESUME_OPTIMIZATION' || value === 'JOB_MATCH_DIAGNOSIS'
    ? value
    : null
}

function validQueryId(value: unknown): string | null {
  if (typeof value !== 'string') return null
  const id = Number(value)
  return Number.isSafeInteger(id) && id > 0 ? String(id) : null
}

function clearPrintState() {
  printPreview.value?.clearPrintScale()
}

async function exportPdf() {
  printError.value = ''
  clearPrintState()
  await nextTick()
  const scale = resolveResumePrintScale(printPreview.value?.measureContentHeight() ?? 0)
  if (scale === null) {
    printError.value = '内容较多，请精简后再导出'
    return
  }
  printPreview.value?.setPrintScale(scale)
  await nextTick()
  window.print()
}
</script>

<template>
  <main class="workspace editor-layout">
    <header class="page-header editor-page-header">
      <div>
        <p class="eyebrow">01 / 简历资产</p>
        <h1>{{ isEditing ? '编辑简历' : '新建简历' }}</h1>
        <p>带 <span class="required-mark">*</span> 的为必填项</p>
      </div>
      <div v-if="isEditing && !loading" class="editor-export-action">
        <button class="editor-export-button" type="button" data-test="export-pdf" @click="exportPdf">
          <Download :size="17" aria-hidden="true" />
          导出一页 PDF
        </button>
        <p v-if="printError" class="editor-export-error" role="alert">{{ printError }}</p>
      </div>
    </header>

    <p v-if="loading" class="empty-state">正在读取简历...</p>
    <template v-else>
      <div
        v-if="!isEditing && parseState !== 'success'"
        class="pdf-import-banner"
        :class="`is-${parseState}`"
        @dragover.prevent
        @drop.prevent="dropPdf"
      >
        <Upload :size="24" aria-hidden="true" />
        <div class="pdf-import-copy">
          <strong v-if="parseState === 'idle'">已有简历 PDF？</strong>
          <strong v-else-if="parseState === 'parsing'">正在解析 {{ parsedFileName }}</strong>
          <strong v-else>解析失败</strong>
          <p v-if="parseState === 'idle'">拖到这里或点击上传，AI 会自动填入下方表单</p>
          <p v-else-if="parseState === 'parsing'">通常需要 10~30 秒，期间仍可编辑表单</p>
          <p v-else>可直接手动填写，或重新选择 PDF</p>
          <span v-if="parseState === 'parsing'" class="pdf-parse-progress" aria-hidden="true"></span>
        </div>
        <label class="pdf-import-trigger">
          {{ parseState === 'failed' ? '重新上传' : '选择 PDF' }}
          <input
            type="file"
            accept="application/pdf"
            :disabled="parseState === 'parsing'"
            @change="importPdf"
          >
        </label>
      </div>

      <p v-if="!isEditing && parseState === 'success'" class="pdf-parse-success" role="status">
        <CircleCheck :size="18" aria-hidden="true" />
        已导入 {{ parsedFileName }}，请校对 AI 解析结果
      </p>

      <form class="editor-form" @submit.prevent="submit">
        <section class="editor-section editor-section-basics">
          <header class="editor-section-head">
            <h2>基本信息 <span class="required-mark">*</span></h2>
          </header>
          <div class="form-row">
            <label>简历名称 *<input v-model.trim="title" name="title" maxlength="200" placeholder="例如：Java 后端实习简历"></label>
            <label>姓名 *<input v-model.trim="form.contact.name" name="contactName" maxlength="80" placeholder="你的姓名"></label>
          </div>
          <div class="form-row">
            <label>目标岗位 *<input v-model.trim="form.targetRole" name="targetRole" maxlength="50" placeholder="Java 开发工程师"></label>
            <label>目标城市<input v-model.trim="form.contact.city" name="contactCity" maxlength="100" placeholder="青岛"></label>
          </div>
          <div class="form-row">
            <label>电话<input v-model.trim="form.contact.phone" name="contactPhone" maxlength="80" autocomplete="tel" placeholder="手机号码"></label>
            <label>邮箱<input v-model.trim="form.contact.email" name="contactEmail" type="email" maxlength="160" autocomplete="email" placeholder="name@example.com"></label>
          </div>
          <div class="form-row">
            <label>目标行业<input v-model.trim="form.targetIndustry" name="targetIndustry" maxlength="80" placeholder="互联网 / 软件"></label>
            <label>期望薪资<input v-model.trim="form.expectedSalary" name="expectedSalary" maxlength="80" placeholder="例如：8-10k"></label>
          </div>
        </section>

        <section class="editor-section editor-section-skills">
          <header class="editor-section-head">
            <h2>技能 <span class="required-mark">*</span></h2>
          </header>
          <SkillTagInput v-model="form.skills" />
        </section>

        <EntrySection
          class="editor-section-education"
          title="教育经历"
          required
          add-label="添加一段教育经历"
          @add="addEducation"
        >
          <article v-for="(entry, index) in form.education" :key="`education-${index}`" class="entry-item">
            <button type="button" class="entry-summary" @click="toggleEntry(`education-${index}`)">
              <span>{{ summary([entry.school, entry.major, entry.degree], `教育经历 ${index + 1}`) }}</span>
              <ChevronDown :size="18" aria-hidden="true" />
            </button>
            <div v-if="expandedEntry === `education-${index}`" class="entry-body">
              <div class="form-row">
                <label>学校 *<input v-model.trim="entry.school" :name="`school-${index}`" maxlength="100"></label>
                <label>专业<input v-model.trim="entry.major" :name="`major-${index}`" maxlength="100"></label>
              </div>
              <div class="form-row">
                <label>学历<input v-model.trim="entry.degree" :name="`degree-${index}`" maxlength="50"></label>
                <label>时间<input v-model.trim="entry.period" :name="`education-period-${index}`" maxlength="50" placeholder="2021.09-2025.06"></label>
              </div>
              <button type="button" class="entry-remove" aria-label="删除这段教育经历" @click="removeEntry(form.education, index, `education-${index}`)">
                <Trash2 :size="16" aria-hidden="true" />
                删除
              </button>
            </div>
          </article>
        </EntrySection>

        <EntrySection title="项目经历" add-label="添加一个项目" @add="addProject">
          <article v-for="(entry, index) in form.projects" :key="`projects-${index}`" class="entry-item">
            <button type="button" class="entry-summary" @click="toggleEntry(`projects-${index}`)">
              <span>{{ summary([entry.name, entry.period], `项目经历 ${index + 1}`) }}</span>
              <ChevronDown :size="18" aria-hidden="true" />
            </button>
            <div v-if="expandedEntry === `projects-${index}`" class="entry-body">
              <div class="form-row">
                <label>项目名称<input v-model.trim="entry.name" :name="`project-name-${index}`" maxlength="100"></label>
                <label>时间<input v-model.trim="entry.period" :name="`project-period-${index}`" maxlength="50"></label>
              </div>
              <div class="form-row">
                <label>担任角色<input v-model.trim="entry.role" :name="`project-role-${index}`" maxlength="50"></label>
                <label>技术栈<input v-model.trim="entry.technologyStack" :name="`project-stack-${index}`" maxlength="300"></label>
              </div>
              <PolishableTextarea v-model="entry.background" label="项目背景" field-type="PROJECT_BACKGROUND" :maxlength="1000" :context="polishContext" />
              <PolishableTextarea v-model="entry.description" label="项目描述" field-type="PROJECT_DESCRIPTION" :context="polishContext" />
              <PolishableTextarea v-model="entry.result" label="项目成果" field-type="PROJECT_RESULT" :maxlength="1000" :context="polishContext" />
              <PolishableTextarea
                :model-value="entry.highlights.join('\n')"
                label="项目亮点（每行一条）"
                field-type="HIGHLIGHT"
                :context="polishContext"
                @update:model-value="updateHighlights(entry, $event)"
              />
              <button type="button" class="entry-remove" aria-label="删除这个项目" @click="removeEntry(form.projects, index, `projects-${index}`)">
                <Trash2 :size="16" aria-hidden="true" />
                删除
              </button>
            </div>
          </article>
        </EntrySection>

        <EntrySection title="实习 / 工作经历" add-label="添加一段经历" @add="addWork">
          <article v-for="(entry, index) in form.workExperience" :key="`work-${index}`" class="entry-item">
            <button type="button" class="entry-summary" @click="toggleEntry(`work-${index}`)">
              <span>{{ summary([entry.organization, entry.role, entry.period], `实习 / 工作经历 ${index + 1}`) }}</span>
              <ChevronDown :size="18" aria-hidden="true" />
            </button>
            <div v-if="expandedEntry === `work-${index}`" class="entry-body">
              <div class="form-row">
                <label>组织 / 公司<input v-model.trim="entry.organization" :name="`work-organization-${index}`" maxlength="120"></label>
                <label>岗位 / 角色<input v-model.trim="entry.role" :name="`work-role-${index}`" maxlength="100"></label>
              </div>
              <label>时间<input v-model.trim="entry.period" :name="`work-period-${index}`" maxlength="50"></label>
              <PolishableTextarea v-model="entry.description" label="工作描述" field-type="WORK_DESCRIPTION" :context="polishContext" />
              <PolishableTextarea
                :model-value="entry.highlights.join('\n')"
                label="工作亮点（每行一条）"
                field-type="HIGHLIGHT"
                :context="polishContext"
                @update:model-value="updateHighlights(entry, $event)"
              />
              <button type="button" class="entry-remove" aria-label="删除这段工作经历" @click="removeEntry(form.workExperience, index, `work-${index}`)">
                <Trash2 :size="16" aria-hidden="true" />
                删除
              </button>
            </div>
          </article>
        </EntrySection>

        <section class="editor-section editor-section-honors">
          <header class="editor-section-head">
            <h2>荣誉奖项 <span class="optional-mark">可选</span></h2>
          </header>
          <div v-for="(_, index) in form.honors" :key="`honor-${index}`" class="honor-row">
            <input v-model.trim="form.honors[index]" :name="`honor-${index}`" maxlength="120" aria-label="荣誉奖项">
            <button type="button" class="icon-button danger" aria-label="删除这项荣誉" @click="form.honors.splice(index, 1)">
              <Trash2 :size="16" aria-hidden="true" />
            </button>
          </div>
          <button type="button" class="entry-add" @click="form.honors.push('')">
            <Plus :size="16" aria-hidden="true" />
            添加一项荣誉
          </button>
        </section>

        <footer class="editor-savebar">
          <div class="editor-save-status" aria-live="polite">
            <p v-if="missing.length" class="missing-hint">还差：{{ missing.join('、') }}</p>
            <p v-else class="complete-hint">必填信息已完整</p>
            <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          </div>
          <div class="editor-save-actions">
            <RouterLink :to="returnTo">取消</RouterLink>
            <button type="submit" :disabled="!canSave || submitting">
              <Save :size="17" aria-hidden="true" />
              {{ submitting ? '正在保存' : (isEditing ? '保存修改' : '保存简历') }}
            </button>
          </div>
        </footer>
      </form>
    </template>
    <ResumePrintPreview ref="printPreview" :title="title" :data="printData" />
  </main>
</template>
