<script setup lang="ts">
import { computed } from 'vue'
import { CheckCircle2, CircleDotDashed, Wrench } from 'lucide-vue-next'
import type { ConversationActivity } from '../stores/conversation'

const props = defineProps<{ activities: ConversationActivity[]; state: string }>()
const entries = computed(() => {
  const merged = props.activities.reduce<typeof props.activities>((result, activity) => {
    const existing = result.findIndex((item) => item.runId === activity.runId && item.tool === activity.tool)
    if (existing >= 0) result.splice(existing, 1, activity)
    else result.push(activity)
    return result
  }, [])
  const latestRunId = merged.length ? merged[merged.length - 1].runId : null
  return merged.map((activity, index) => ({
    ...activity,
    key: `${activity.runId}-${index}`,
    status: activity.status === 'succeeded'
      || props.state === 'done'
      || activity.runId !== latestRunId
      || merged.slice(index + 1).some((later) => later.runId === activity.runId)
      ? 'succeeded' as const
      : 'running' as const,
  }))
})
</script>

<template>
  <aside class="activity-rail" aria-label="智面活动">
    <div class="activity-heading"><Wrench :size="18" /><h2>智面正在处理</h2></div>
    <p v-if="!entries.length" class="activity-empty">发送准备目标后，这里会显示处理进度。</p>
    <ol v-else class="activity-list">
      <li v-for="entry in entries" :key="entry.key">
        <CheckCircle2 v-if="entry.status === 'succeeded'" :size="18" aria-hidden="true" />
        <CircleDotDashed v-else class="activity-running" :size="18" aria-hidden="true" />
        <div><strong>{{ entry.title || '正在整理准备信息' }}</strong><p>{{ entry.summary || '智面正在准备下一步。' }}</p><span>{{ entry.status === 'succeeded' ? '已完成' : '进行中' }}</span></div>
      </li>
    </ol>
    <p v-if="state === 'streaming'" class="activity-state" aria-live="polite">正在生成准备建议</p>
    <p v-else-if="state === 'done'" class="activity-state">本次处理已完成</p>
  </aside>
</template>
