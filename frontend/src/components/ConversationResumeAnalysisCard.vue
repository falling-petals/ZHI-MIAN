<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { CheckCircle2, FileDown, FilePenLine, FileSearch2, LoaderCircle } from 'lucide-vue-next'
import type { ConversationAnalysisResultPayload } from '../types/api'

const props = defineProps<{
  payload: ConversationAnalysisResultPayload
  savePending?: boolean
  saveFeedback?: string
  savedResumeId?: number
  savedChangeCount?: number
}>()
const emit = defineEmits<{
  save: [request: { mode: 'OVERWRITE' | 'NEW_VERSION'; selectedChangeIds: string[] }]
}>()
const analysis = computed(() => props.payload.data)
const title = computed(() => props.payload.mode === 'JOB_MATCH_DIAGNOSIS' ? '岗位匹配诊断' : '简历优化')
const subtitle = computed(() => props.payload.mode === 'JOB_MATCH_DIAGNOSIS' ? '简历与岗位洞察的匹配建议' : '只基于真实简历的优化建议')
const changes = computed(() => props.payload.data.optimizationChanges ?? [])
const selectedChangeIds = ref<string[]>([])
const selectedCount = computed(() => selectedChangeIds.value.length)
const isOptimization = computed(() => props.payload.mode === 'RESUME_OPTIMIZATION')
const canSaveDraft = computed(() => isOptimization.value && props.payload.analysisId !== undefined
  && changes.value.length > 0 && props.savedResumeId === undefined)

watch(
  () => [props.payload.analysisId, changes.value.map((change) => change.id).join('|')] as const,
  () => { selectedChangeIds.value = changes.value.map((change) => change.id) },
  { immediate: true },
)

function requestSave(mode: 'OVERWRITE' | 'NEW_VERSION') {
  emit('save', { mode, selectedChangeIds: [...selectedChangeIds.value] })
}
</script>

<template>
  <section class="conversation-result resume-analysis-card" :aria-label="title">
    <header><div><p><FileSearch2 :size="18" />{{ title }}</p><h2>{{ subtitle }}</h2></div><strong>{{ analysis.matchScore }}<small>/100</small></strong></header>
    <div class="resume-analysis-skills"><div><b>已有能力</b><span v-for="skill in analysis.existingSkills" :key="`existing-${skill}`">{{ skill }}</span><em v-if="!analysis.existingSkills.length">暂无识别结果</em></div><div><b>待补表达</b><span v-for="skill in analysis.missingSkills" :key="`missing-${skill}`">{{ skill }}</span><em v-if="!analysis.missingSkills.length">暂无明显缺口</em></div></div>
    <ol class="conversation-recommendations"><li v-for="item in analysis.recommendations" :key="item.issue"><span :data-priority="item.priority">{{ item.priority }}</span><div><strong>{{ item.issue }}</strong><p>{{ item.action }}</p><small v-if="item.rewriteExample">{{ item.rewriteExample }}</small></div></li></ol>
    <details v-if="isOptimization && changes.length" class="resume-analysis-changes" open>
      <summary>可应用修改，共 {{ changes.length }} 项</summary>
      <div class="resume-analysis-change-list">
        <label v-for="change in changes" :key="change.id" class="resume-analysis-change">
          <input v-model="selectedChangeIds" type="checkbox" :value="change.id" :disabled="savePending || savedResumeId !== undefined">
          <span class="resume-change-content">
            <strong>{{ change.label }}</strong>
            <template v-if="change.kind === 'TEXT_REWRITE'">
              <span class="resume-change-before"><b>原文</b>{{ change.textRewrite.before }}</span>
              <span class="resume-change-after"><b>优化后</b>{{ change.textRewrite.after }}</span>
            </template>
            <template v-else-if="change.kind === 'SKILL_ORGANIZATION'">
              <span class="resume-change-before"><b>原顺序</b>{{ change.skills.before.join('、') }}</span>
              <span class="resume-change-after"><b>整理后</b>{{ change.skills.after.join('、') }}</span>
            </template>
            <template v-else>
              <span class="resume-change-before"><b>原顺序</b>{{ change.reorder.beforeLabels.join(' → ') }}</span>
              <span class="resume-change-after"><b>调整后</b>{{ change.reorder.afterLabels.join(' → ') }}</span>
            </template>
          </span>
        </label>
      </div>
    </details>
    <footer v-if="canSaveDraft" class="resume-analysis-save">
      <div><strong>已验证可应用修改</strong><p>保存后可继续在“我的简历”中编辑和导出</p></div>
      <div class="resume-analysis-save-actions">
        <button type="button" :disabled="savePending || selectedCount === 0" @click="requestSave('OVERWRITE')"><LoaderCircle v-if="savePending" class="is-spinning" :size="16" /><FileDown v-else :size="16" />应用 {{ selectedCount }} 项并覆盖</button>
        <button type="button" :disabled="savePending || selectedCount === 0" @click="requestSave('NEW_VERSION')"><FileDown :size="16" />应用 {{ selectedCount }} 项并另存</button>
      </div>
      <p v-if="saveFeedback" class="resume-analysis-save-feedback" role="status">{{ saveFeedback }}</p>
    </footer>
    <footer v-else-if="isOptimization && savedResumeId" class="resume-analysis-save is-saved">
      <div><strong><CheckCircle2 :size="17" />已应用 {{ savedChangeCount }} 项修改</strong><p>修改已写入简历，可以继续检查和编辑</p></div>
      <RouterLink :to="`/resumes/${savedResumeId}/edit`">查看简历</RouterLink>
    </footer>
    <footer v-else-if="isOptimization && !changes.length" class="resume-analysis-save is-empty">
      <div><strong>本次未生成可安全应用的修改</strong><p>建议中涉及的新信息需要你确认或补充后才能写入简历。</p></div>
      <RouterLink :to="`/resumes/${payload.resumeId}/edit`"><FilePenLine :size="16" />去补充简历信息</RouterLink>
    </footer>
  </section>
</template>
