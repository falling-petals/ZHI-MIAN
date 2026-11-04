<script setup lang="ts">
import { computed } from 'vue'
import type { ResearchStatus } from '../types/api'

const props = defineProps<{ status: ResearchStatus; sampleCount: number }>()

const labels: Record<ResearchStatus, string> = {
  PENDING: '任务已创建',
  RUNNING: 'Agent 正在调研',
  SUCCEEDED: '岗位洞察已生成',
  FAILED: '调研未完成',
  INSUFFICIENT_SAMPLES: '有效样本不足',
}

const descriptions: Record<ResearchStatus, string> = {
  PENDING: '正在等待 Agent 接手，通常会在几十秒内开始。',
  RUNNING: '正在检索、阅读并归纳公开岗位，通常几十秒，最长约 2 分钟。页面会自动刷新。',
  SUCCEEDED: '公开样本已经完成结构化归纳，可以继续优化简历或准备面试。',
  FAILED: '本次处理没有完成，可以调整条件后重新发起。',
  INSUFFICIENT_SAMPLES: '当前公开信息不足以形成可靠结论，可以换个岗位名称或城市再试。',
}

const active = computed(() => props.status === 'PENDING' || props.status === 'RUNNING')
</script>

<template>
  <section class="task-status" :data-status="status">
    <span class="status-dot" aria-hidden="true"></span>
    <div class="task-status-copy">
      <strong>{{ labels[status] }}</strong>
      <p>{{ descriptions[status] }}</p>
    </div>
    <span v-if="sampleCount > 0" class="sample-count">已整理 {{ sampleCount }} 份样本</span>
    <div v-if="active" class="task-status-progress" aria-hidden="true"><span></span></div>
  </section>
</template>
