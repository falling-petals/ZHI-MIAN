<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ArrowLeft, CheckCircle2, CircleAlert, LoaderCircle, Route, Sparkles } from 'lucide-vue-next'
import { errorMessage } from '../api/http'
import { getInterview } from '../api/interview'
import type { InterviewSession } from '../types/api'
import InterviewChat from '../components/InterviewChat.vue'

const props = defineProps<{ id: string }>()
const session = ref<InterviewSession | null>(null)
const error = ref('')
const scoreLabel = computed(() => {
  const score = session.value?.report?.overallScore ?? 0
  if (score >= 85) return '表现扎实，已经具备较好的岗位表达能力'
  if (score >= 70) return '基础不错，补强关键细节后会更有说服力'
  if (score >= 60) return '核心方向正确，需要提高回答的完整度'
  return '建议优先补齐基础知识与项目表达框架'
})
onMounted(async () => {
  try { session.value = await getInterview(props.id) } catch (caught) { error.value = errorMessage(caught) }
})
</script>

<template>
  <main class="interview-report-page" id="main-content" tabindex="-1">
    <header class="interview-report-header"><RouterLink class="icon-button" to="/interviews" aria-label="返回面试记录" title="返回面试记录"><ArrowLeft :size="20" /></RouterLink><div><span class="interview-badge"><CheckCircle2 :size="15" />面试已结束</span><h1>面试表现复盘</h1><p>从本次对话中提炼优势、短板和下一步练习重点。</p></div></header>
    <p v-if="error" class="form-error">{{ error }}</p>
    <div v-else-if="!session" class="interview-loading" role="status"><LoaderCircle :size="20" />正在读取面试记录…</div>
    <template v-else>
      <section class="interview-report-meta"><span>{{ session.targetRole || '求职岗位' }}</span><span>{{ session.turns.filter(turn => turn.answer).length }} 轮回答</span><span>只读复盘</span></section>
      <template v-if="session.report">
        <section class="interview-report-overview">
          <article class="report-score-card"><p>综合表现</p><div><strong>{{ session.report.overallScore }}</strong><small>/100</small></div><span>{{ scoreLabel }}</span><i aria-hidden="true"><b :style="{ width: `${session.report.overallScore}%` }"></b></i></article>
          <article class="report-insight is-strength"><header><span><Sparkles :size="17" /></span><h2>本次优势</h2></header><ul><li v-for="item in session.report.strengths" :key="item">{{ item }}</li></ul></article>
          <article class="report-insight is-improvement"><header><span><CircleAlert :size="17" /></span><h2>优先改进</h2></header><ul><li v-for="item in session.report.improvements" :key="item">{{ item }}</li></ul></article>
        </section>
        <section class="report-next-steps"><header><span><Route :size="18" /></span><div><p>行动清单</p><h2>下一步这样准备</h2></div></header><ol><li v-for="(item, index) in session.report.recommendations" :key="item"><span>{{ String(index + 1).padStart(2, '0') }}</span><p>{{ item }}</p></li></ol></section>
      </template>
      <section class="interview-report-transcript"><div class="report-section-heading"><span class="eyebrow">完整对话</span><small>本页只读，面试已结束</small></div><InterviewChat :turns="session.turns" /></section>
    </template>
  </main>
</template>
