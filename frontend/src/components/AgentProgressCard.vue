<script setup lang="ts">
import { Check, ChevronDown, CircleDashed, Search, Sparkles } from 'lucide-vue-next'
import { computed } from 'vue'
import type { ConversationActivity } from '../stores/conversation'

const props = defineProps<{ activities: ConversationActivity[]; state: string }>()
const latestRunId = computed(() => props.activities[props.activities.length - 1]?.runId)
const entries = computed(() => props.activities
  .filter((activity) => activity.runId === latestRunId.value)
  .reduce<ConversationActivity[]>((result, activity) => {
    const index = result.findIndex((item) => item.runId === activity.runId && item.tool === activity.tool)
    if (index >= 0) result.splice(index, 1, activity)
    else result.push(activity)
    return result
  }, []))
const running = computed(() => props.state === 'connecting' || props.state === 'streaming'
  || entries.value.some((entry) => entry.status === 'running'))
const heading = computed(() => running.value ? '智面正在处理' : `已完成 ${entries.value.length} 个步骤`)
const researching = computed(() => entries.value.some((entry) => entry.tool === 'job-research'))
const diagnosing = computed(() => entries.value.some((entry) => entry.tool === 'resume-analysis'))
</script>

<template>
  <section v-if="researching" data-test="research-progress" class="research-progress" role="status" aria-live="polite">
    <div class="research-progress-heading"><span><Search :size="17" />调研中……</span></div>
    <div class="research-progress-track" aria-hidden="true"><i></i></div>
    <p>正在收集、筛选并归纳公开岗位，完成后结果会自动显示在当前对话中。</p>
  </section>
  <section v-else-if="diagnosing" data-test="analysis-progress" class="research-progress" role="status" aria-live="polite">
    <div class="research-progress-heading"><span><Sparkles :size="17" />诊断中……</span></div>
    <div class="research-progress-track" aria-hidden="true"><i></i></div>
    <p>正在读取你的简历，整理可直接执行的修改建议。</p>
  </section>
  <details v-else class="agent-progress" :open="running">
    <summary><Sparkles :size="17" /><span>{{ heading }}</span><small>{{ running ? '进行中' : '查看过程' }}</small><ChevronDown class="progress-chevron" :size="16" /></summary>
    <ol>
      <li v-for="(entry, index) in entries" :key="`${entry.runId}-${entry.tool}-${index}`">
        <Check v-if="entry.status === 'succeeded'" :size="16" aria-hidden="true" />
        <CircleDashed v-else class="progress-running" :size="16" aria-hidden="true" />
        <span><strong>{{ entry.title || '正在整理信息' }}</strong><small>{{ entry.summary || '正在准备下一步' }}</small></span>
      </li>
    </ol>
  </details>
</template>
