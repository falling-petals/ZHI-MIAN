<script setup lang="ts">
import { computed } from 'vue'
import { FileDown, FilePenLine, Play, UserRound } from 'lucide-vue-next'
import type { ConversationWorkflow, ProfileReadinessResultPayload } from '../types/api'

const props = defineProps<{ payload: ProfileReadinessResultPayload; savePending?: boolean; interviewPending?: boolean; existingResumeId?: number | null }>()
const emit = defineEmits<{ resumes: []; save: [mode: 'NEW_VERSION' | 'OVERWRITE']; startInterview: []; selectResume: [workflow: ConversationWorkflow] }>()
const hasExisting = () => props.existingResumeId !== null && props.existingResumeId !== undefined
const title = computed(() => {
  if (props.payload.savedResumeId) return '已保存到我的简历'
  if (props.payload.resumeSelectionRequired) return '请选择本次使用的简历'
  if (props.payload.missingProfileFields.length) return `还差 ${props.payload.missingProfileFields.length} 项资料`
  if (props.payload.offerStartInterview) return '面试资料已就绪'
  if (props.payload.offerSaveResume) return '资料可以保存'
  return '求职资料'
})
const description = computed(() => {
  if (props.payload.savedResumeId) return '这份简历已同步到“我的简历”，可以继续开始模拟面试。'
  if (props.payload.resumeSelectionRequired) return '可以使用已有简历、上传 PDF，或重新创建一份'
  if (props.payload.missingProfileFields.length) return '继续在对话中补充，收集完成后即可保存并开始面试'
  if (props.payload.offerStartInterview && props.payload.offerSaveResume) return '可以先保存简历，也可以直接进入模拟面试'
  if (props.payload.offerStartInterview) return '可以直接进入模拟面试'
  if (props.payload.offerSaveResume) return hasExisting() ? '可覆盖当前简历，或另存为新版本' : '可以保存到“我的简历”'
  return '资料状态已更新'
})
</script>

<template>
  <section class="profile-action-card" :class="{ 'is-ready': !payload.missingProfileFields.length }" aria-label="求职资料状态">
    <header class="profile-card-title"><span class="profile-card-icon"><UserRound :size="18" /></span><div><h2>{{ title }}</h2><p>{{ description }}</p></div><button v-if="payload.missingProfileFields.length && !payload.resumeSelectionRequired" class="profile-edit-link" type="button" @click="emit('resumes')"><FilePenLine :size="15" />编辑简历</button></header>
    <ul v-if="payload.missingProfileFields.length && !payload.resumeSelectionRequired" class="profile-missing"><li v-for="field in payload.missingProfileFields" :key="field">{{ field }}</li></ul>
    <div v-if="payload.resumeSelectionRequired && payload.materialIntent && payload.materialIntent !== 'RESEARCH'" class="profile-card-actions"><button class="primary" type="button" @click="emit('selectResume', payload.materialIntent)"><FilePenLine :size="17" />选择或新建简历</button></div>
    <div v-else-if="payload.offerSaveResume || payload.offerStartInterview" class="profile-card-actions profile-save-actions">
      <template v-if="payload.offerSaveResume && hasExisting()"><button type="button" :disabled="savePending || interviewPending" @click="emit('save', 'OVERWRITE')"><FileDown :size="17" />覆盖当前简历</button><button type="button" :disabled="savePending || interviewPending" @click="emit('save', 'NEW_VERSION')"><FileDown :size="17" />另存为新版本</button></template>
      <button v-else-if="payload.offerSaveResume" type="button" :disabled="savePending || interviewPending" @click="emit('save', 'NEW_VERSION')"><FileDown :size="17" />{{ savePending ? '处理中…' : '保存到我的简历' }}</button>
      <button v-if="payload.offerStartInterview" class="primary" type="button" :disabled="interviewPending || savePending" @click="emit('startInterview')"><Play :size="17" />{{ interviewPending ? '正在准备面试…' : '开始模拟面试' }}</button>
    </div>
  </section>
</template>
