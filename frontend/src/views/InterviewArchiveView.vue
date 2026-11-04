<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ArrowRight, CheckCircle2, CirclePlay, Clock3, LoaderCircle, MessageSquarePlus, RotateCw } from 'lucide-vue-next'
import { errorMessage } from '../api/http'
import { listInterviews } from '../api/interview'
import type { InterviewSummary } from '../types/api'

const interviews = ref<InterviewSummary[]>([])
const loading = ref(true)
const error = ref('')
const inProgress = computed(() => interviews.value.filter(item => item.status === 'IN_PROGRESS'))
const completed = computed(() => interviews.value.filter(item => item.status === 'COMPLETED'))

onMounted(load)

async function load() {
  loading.value = true
  error.value = ''
  try {
    interviews.value = await listInterviews()
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    loading.value = false
  }
}

function dateTime(value: string | null) {
  if (!value) return '尚未完成'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return new Intl.DateTimeFormat('zh-CN', {
    month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false,
  }).format(date)
}
</script>

<template>
  <main class="workspace interview-archive" id="main-content" tabindex="-1">
    <header class="archive-header">
      <div>
        <p class="eyebrow">模拟面试档案</p>
        <h1>面试记录</h1>
        <p>继续未完成的练习，或回看已经生成的复盘。</p>
      </div>
      <RouterLink class="button-link archive-new" to="/prepare"><MessageSquarePlus :size="18" />准备新面试</RouterLink>
    </header>

    <div v-if="loading" class="archive-loading" role="status"><LoaderCircle :size="20" />正在读取面试记录...</div>
    <section v-else-if="error" class="archive-error" role="alert">
      <p>{{ error }}</p><button type="button" @click="load"><RotateCw :size="17" />重新加载</button>
    </section>
    <section v-else-if="!interviews.length" class="archive-empty">
      <CirclePlay :size="30" />
      <h2>还没有面试记录</h2>
      <p>在智面助手中说明目标岗位和经历，就能直接开始一场模拟面试。</p>
      <RouterLink class="button-link" to="/prepare">前往智面助手</RouterLink>
    </section>
    <template v-else>
      <section class="archive-section" aria-labelledby="in-progress-heading">
        <div class="archive-section-title">
          <div><CirclePlay :size="20" /><h2 id="in-progress-heading">进行中</h2></div><span>{{ inProgress.length }}</span>
        </div>
        <div v-if="inProgress.length" class="archive-list">
          <RouterLink v-for="item in inProgress" :key="item.id" class="archive-row" :to="`/interviews/${item.id}`">
            <span class="archive-state is-progress"><Clock3 :size="16" />待继续</span>
            <span class="archive-main"><strong>{{ item.targetRole }}</strong><small>创建于 {{ dateTime(item.createdAt) }}</small></span>
            <span class="archive-count">已回答 <strong>{{ item.answeredCount }}</strong> 题</span>
            <span class="archive-action">继续面试<ArrowRight :size="17" /></span>
          </RouterLink>
        </div>
        <p v-else class="archive-section-empty">当前没有待完成的面试。</p>
      </section>

      <section class="archive-section" aria-labelledby="completed-heading">
        <div class="archive-section-title">
          <div><CheckCircle2 :size="20" /><h2 id="completed-heading">已完成</h2></div><span>{{ completed.length }}</span>
        </div>
        <div v-if="completed.length" class="archive-list">
          <RouterLink v-for="item in completed" :key="item.id" class="archive-row" :to="`/interviews/${item.id}/report`">
            <span class="archive-state is-complete"><CheckCircle2 :size="16" />已完成</span>
            <span class="archive-main"><strong>{{ item.targetRole }}</strong><small>完成于 {{ dateTime(item.completedAt) }}</small></span>
            <span class="archive-count">共回答 <strong>{{ item.answeredCount }}</strong> 题</span>
            <span class="archive-action">查看报告<ArrowRight :size="17" /></span>
          </RouterLink>
        </div>
        <p v-else class="archive-section-empty">完成面试后，报告会归档在这里。</p>
      </section>
    </template>
  </main>
</template>
