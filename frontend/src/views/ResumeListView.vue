<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Pencil, Trash2 } from 'lucide-vue-next'
import { deleteResume, listResumes } from '../api/resume'
import { errorMessage } from '../api/http'
import type { Resume } from '../types/api'

const resumes = ref<Resume[]>([])
const error = ref('')
const loading = ref(true)
const deletingId = ref<number | null>(null)

onMounted(async () => {
  try {
    resumes.value = await listResumes()
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    loading.value = false
  }
})

async function removeResume(resume: Resume) {
  if (deletingId.value !== null) return
  if (!window.confirm('删除后，新对话将不能再选择这份简历。确定删除吗？')) return
  deletingId.value = resume.id
  error.value = ''
  try {
    await deleteResume(resume.id)
    resumes.value = resumes.value.filter((item) => item.id !== resume.id)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    deletingId.value = null
  }
}
</script>

<template>
  <main class="workspace">
    <header class="page-header">
      <div><p class="eyebrow">01 / 简历资产</p><h1>我的简历</h1><p>集中管理用于岗位诊断和模拟面试的真实经历。</p></div>
      <RouterLink class="button-link" to="/resumes/new">新建简历</RouterLink>
    </header>
    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="loading" class="empty-state">正在读取简历...</p>
    <section v-else-if="resumes.length" class="resume-grid">
      <article v-for="resume in resumes" :key="resume.id" class="resume-card" :data-resume-id="resume.id">
        <div class="resume-card-heading">
          <div><p class="eyebrow">V{{ resume.versionNo }}</p><h2>{{ resume.title }}</h2><p>{{ resume.targetRole || '未设置目标岗位' }} <span v-if="resume.targetCity">/ {{ resume.targetCity }}</span></p></div>
          <div class="resume-card-actions">
            <RouterLink data-test="edit-resume" class="icon-button" :to="`/resumes/${resume.id}/edit`" aria-label="编辑简历" title="编辑简历"><Pencil :size="18" /></RouterLink>
            <button data-test="delete-resume" class="icon-button danger" type="button" :disabled="deletingId !== null" aria-label="删除简历" title="删除简历" @click="removeResume(resume)"><Trash2 :size="18" /></button>
          </div>
        </div>
        <p class="resume-preview">{{ resume.rawText }}</p>
      </article>
    </section>
    <section v-else class="empty-state"><p>还没有简历。</p><RouterLink to="/resumes/new">创建第一份简历</RouterLink></section>
  </main>
</template>
