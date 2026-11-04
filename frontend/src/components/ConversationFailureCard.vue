<script setup lang="ts">
import { AlertTriangle, RefreshCw } from 'lucide-vue-next'
import type { ResultCard } from '../types/api'

defineProps<{ card: ResultCard; retryPending?: boolean }>()
defineEmits<{ retry: [] }>()
</script>

<template>
  <section class="conversation-failure" role="alert">
    <AlertTriangle :size="19" />
    <div><strong>{{ card.title || '这次任务未完成' }}</strong><p>{{ card.summary || '暂时无法完成，请重试。' }}</p></div>
    <button type="button" :disabled="retryPending" @click="$emit('retry')"><RefreshCw :size="16" />{{ retryPending ? '正在重试…' : '重试' }}</button>
  </section>
</template>
