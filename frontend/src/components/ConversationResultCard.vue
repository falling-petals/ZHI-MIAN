<script setup lang="ts">
import { computed } from 'vue'
import { ArrowUpRight, BriefcaseBusiness, Play } from 'lucide-vue-next'
import type { MarketSummaryResultPayload, ResultCard } from '../types/api'

export type MarketResultCard = ResultCard & { marketSummary: MarketSummaryResultPayload }

const props = defineProps<{ card: MarketResultCard; interviewPending?: boolean }>()
const emit = defineEmits<{
  action: [jobResearchTaskId?: number | null]
  interview: [jobResearchTaskId?: number | null]
}>()
const market = computed(() => props.card.marketSummary)
const safeSummary = computed(() => market.value.summary || props.card.summary || '智面已生成一份岗位准备摘要。')
</script>

<template>
  <section class="conversation-result" aria-label="岗位洞察">
    <div class="result-title"><BriefcaseBusiness :size="19" /><div><p>岗位洞察</p><h2>{{ card.title || '准备摘要' }}</h2></div></div>
    <p class="result-summary">{{ safeSummary }}</p>
    <div class="result-details">
      <div class="result-skills"><strong>核心要求</strong><span v-for="skill in market.requiredSkills" :key="`detail-required-${skill}`">{{ skill }}</span><em v-if="!market.requiredSkills.length">暂无</em></div>
      <div class="result-skills result-preferred"><strong>加分项</strong><span v-for="skill in market.preferredSkills" :key="`preferred-${skill}`">{{ skill }}</span><em v-if="!market.preferredSkills.length">暂无</em></div>
      <div v-if="market.marketKeywords.length" class="result-keywords"><strong>关键词</strong><span v-for="keyword in market.marketKeywords" :key="keyword">{{ keyword }}</span></div>
    </div>
    <div class="result-actions">
      <button class="result-action primary" type="button" data-test="interview-action" :disabled="interviewPending" @click="emit('interview', card.jobResearchTaskId)"><Play :size="18" />{{ interviewPending ? '正在准备面试…' : '开始模拟面试' }}</button>
      <button class="result-action" type="button" data-test="market-action" @click="emit('action', card.jobResearchTaskId)">查看岗位洞察<ArrowUpRight :size="18" /></button>
    </div>
  </section>
</template>
