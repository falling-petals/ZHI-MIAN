<script setup lang="ts">
import { MessageCircle, UserRound } from 'lucide-vue-next'
import type { InterviewTurn } from '../types/api'

defineProps<{ turns: InterviewTurn[] }>()
</script>

<template>
  <section class="interview-chat-stream" aria-label="面试对话">
    <article v-for="turn in turns" :key="turn.id" class="interview-turn" :class="{ 'is-pending': !turn.answer }">
      <div class="interview-speaker interview-speaker-ai"><span><MessageCircle :size="16" /></span><strong>智面面试官</strong><small>{{ turn.followUp ? '追问' : `第 ${turn.turnNo} 轮` }}</small></div>
      <div class="interview-question">{{ turn.question }}</div>
      <div v-if="turn.answer" class="interview-speaker interview-speaker-user"><span><UserRound :size="16" /></span><strong>你的回答</strong></div>
      <div v-if="turn.answer" class="interview-answer">{{ turn.answer }}</div>
      <div v-if="turn.evaluation" class="interview-feedback"><div class="feedback-score">{{ turn.evaluation.score }}<small>/100</small></div><div><p>{{ turn.evaluation.feedback || '这轮回答已记录。' }}</p><div v-if="turn.evaluation.improvements?.length" class="feedback-hint">下一步：{{ turn.evaluation.improvements.join('；') }}</div></div></div>
    </article>
  </section>
</template>
