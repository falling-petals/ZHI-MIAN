<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { createJobResearch } from '../api/jobResearch'
import { errorMessage } from '../api/http'

const router = useRouter()
const role = ref('')
const city = ref('')
const keywords = ref('')
const error = ref('')
const submitting = ref(false)

async function submit() {
  error.value = ''
  submitting.value = true
  try {
    const task = await createJobResearch({ role: role.value, city: city.value, keywords: keywords.value })
    await router.push(`/job-researches/${task.id}`)
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="workspace"><header class="page-header"><div><p class="eyebrow">02 / 岗位洞察</p><h1>发起岗位调研</h1><p>用公开岗位描述建立可追溯的能力需求样本。</p></div></header><form class="editor-form research-form" @submit.prevent="submit"><label>目标岗位<input v-model.trim="role" required maxlength="200" placeholder="例如：Java 后端开发工程师"></label><label>目标城市<input v-model.trim="city" required maxlength="100" placeholder="例如：青岛"></label><label>补充关键词<input v-model.trim="keywords" maxlength="500" placeholder="例如：Spring Boot、Redis、实习"></label><p v-if="error" class="form-error">{{ error }}</p><div class="form-actions"><RouterLink to="/resumes">返回简历库</RouterLink><button :disabled="submitting">{{ submitting ? '正在创建' : '开始调研' }}</button></div></form></main>
</template>
