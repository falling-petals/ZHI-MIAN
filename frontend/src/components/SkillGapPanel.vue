<script setup lang="ts">
import type { ResumeRecommendation } from '../types/api'

defineProps<{
  existingSkills: string[]
  missingSkills: string[]
  recommendations: ResumeRecommendation[]
}>()
</script>

<template>
  <section class="gap-panel">
    <div><p class="eyebrow">已有能力</p><p class="chip-line"><span v-for="skill in existingSkills" :key="skill">{{ skill }}</span><em v-if="!existingSkills.length">暂无识别结果</em></p></div>
    <div><p class="eyebrow">待补能力</p><p class="chip-line missing"><span v-for="skill in missingSkills" :key="skill">{{ skill }}</span><em v-if="!missingSkills.length">暂无明显缺口</em></p></div>
    <ol class="recommendation-list"><li v-for="item in recommendations" :key="item.issue"><b :data-priority="item.priority">{{ item.priority }}</b><div><strong>{{ item.issue }}</strong><p>{{ item.action }}</p><small>{{ item.rewriteExample }}</small></div></li></ol>
  </section>
</template>
