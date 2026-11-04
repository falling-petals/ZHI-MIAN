<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { createResumeAnalysis } from '../api/analysis'
import { errorMessage } from '../api/http'
import { listResumes } from '../api/resume'
import type { Resume, ResumeAnalysisResult } from '../types/api'
import SkillGapPanel from '../components/SkillGapPanel.vue'

const resumes = ref<Resume[]>([])
const resumeId = ref<number>()
const result = ref<ResumeAnalysisResult | null>(null)
const error = ref('')
const submitting = ref(false)

onMounted(async () => {
  try {
    resumes.value = await listResumes()
    if (resumes.value.length === 1) resumeId.value = resumes.value[0].id
  } catch (caught) {
    error.value = errorMessage(caught)
  }
})

async function analyze() {
  if (!resumeId.value) return
  submitting.value = true
  error.value = ''
  try {
    result.value = await createResumeAnalysis(resumeId.value)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="workspace resume-analysis" id="main-content" tabindex="-1">
    <header class="page-header">
      <div>
        <p class="eyebrow">03 / 简历优化</p>
        <h1>让简历更像真实的你</h1>
        <p>智面只读取你简历里已经写明的经历，给出可执行的表达和结构建议，不会把未体现的技能当成已掌握。</p>
      </div>
      <RouterLink class="button-link secondary" to="/prepare">返回智面助手</RouterLink>
    </header>
    <form class="editor-form selector-form" @submit.prevent="analyze">
      <label>选择要优化的简历
        <select v-model.number="resumeId" required>
          <option :value="undefined" disabled>请选择简历</option>
          <option v-for="resume in resumes" :key="resume.id" :value="resume.id">{{ resume.title }} / V{{ resume.versionNo }}</option>
        </select>
      </label>
      <div class="form-actions">
        <p v-if="error" class="form-error">{{ error }}</p>
        <button :disabled="submitting || !resumes.length">{{ submitting ? '正在读取简历…' : '开始简历优化' }}</button>
      </div>
    </form>
    <section v-if="result" class="analysis-result">
      <article class="score-card">
        <p class="eyebrow">简历完成度</p>
        <strong>{{ result.data.matchScore }}<small>/100</small></strong>
        <p>分数只帮助你快速定位表达缺口，真正的技能判断以简历事实为准。</p>
      </article>
      <SkillGapPanel :existing-skills="result.data.existingSkills" :missing-skills="result.data.missingSkills" :recommendations="result.data.recommendations" />
    </section>
  </main>
</template>
